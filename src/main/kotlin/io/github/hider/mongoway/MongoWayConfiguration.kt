package io.github.hider.mongoway

import com.mongodb.MongoClientSettings
import io.github.hider.mongoway.errors.StartupException
import org.bson.codecs.configuration.CodecProvider
import org.bson.codecs.configuration.CodecRegistries
import org.bson.codecs.configuration.CodecRegistry
import org.bson.codecs.pojo.ClassModel
import org.bson.codecs.pojo.PojoCodecProvider
import org.springframework.boot.ApplicationRunner
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.io.FileSystemResourceLoader
import org.springframework.core.io.Resource
import org.springframework.shell.core.NonInteractiveShellRunner
import org.springframework.shell.core.ShellRunner
import org.springframework.shell.core.command.*
import java.io.PrintWriter


@Configuration
class MongoWayConfiguration {
    private val outputWriter = PrintWriter(System.out)

    @Bean
    fun customCodecRegistry(): CodecRegistry {
        return CodecRegistries.fromRegistries(
            MongoClientSettings.getDefaultCodecRegistry(),
            CodecRegistries.fromProviders(sourceTypeMap.toCodecProvider()),
        )
    }

    @Bean
    fun mongoWayResourceLoader(): FileSystemResourceLoader {
        return object : FileSystemResourceLoader() {
            override fun getResource(location: String): Resource {
                if (location.startsWith("/")) {
                    return super.getResource("file:$location")
                }
                return super.getResource(location)
            }
        }
    }

    @Bean
    fun env() = Env(
        System.getProperty("user.name").blankToNull() ?: "??",
        System.getenv("HOSTNAME").blankToNull()
            ?: System.getenv("COMPUTERNAME").blankToNull()
            ?: Runtime.getRuntime()
                .runCatching {
                    exec(arrayOf("hostname"))
                }
                .map { process ->
                    process.inputReader().use {
                        it.readLine().ifBlank { null }
                    }
                }
                .onFailure {
                    System.err.println("Unable to determine system hostname")
                }
                .getOrNull()
    )

    @Workaround
    @Bean
    fun mongoWayCommandParser(commandRegistry: CommandRegistry): CommandParser {
        return object : DefaultCommandParser(commandRegistry) {
            override fun parse(input: String): ParsedInput {
                val words = tokenize(input)
                // https://docs.spring.io/spring-shell/reference/commands/syntax.html#_parsing_rules
                if (words.size > 1
                    // Commands support stdin input via the "-" argument
                    && words.first() in setOf("validate", "update")
                    && words.last() == "-"
                ) {
                    val trimmedInput = input.trimEnd()
                    return super.parse(trimmedInput.dropLast(1) + "\"-\"")
                }
                return super.parse(input)
            }
        }
    }

    @Bean
    fun mongoWayShellRunner(commandParser: CommandParser, commandRegistry: CommandRegistry): ShellRunner {
        return NonInteractiveShellRunner(commandParser, commandRegistry, outputWriter)
    }

    @Workaround
    @Bean
    fun springShellApplicationRunner(shellRunner: ShellRunner): ApplicationRunner {
        return { args ->
            try {
                shellRunner.run(args.sourceArgs)
            } catch (e: CommandExecutionException) {
                if (e.exitCode == ExitStatus.USAGE_ERROR.code()) {
                    // Make sure the error message is printed to the output before throwing the exception
                    outputWriter.flush()

                    val command = args
                        .sourceArgs
                        .firstOrNull()
                        ?: "<command>"
                    throw StartupException("Invalid usage. See '$command --help' for help.", e)
                }
                throw e
            } catch (e: CommandNotFoundException) {
                throw StartupException(
                    "No such command \u001B[3m${e.commandName}\u001B[0m. See 'help' for the available commands.",
                    e
                )
            }
        }
    }

    data class Env(
        val username: String,
        val hostname: String?,
    )
}

private fun Map<Class<out ChangeAction>, String>.toCodecProvider(): CodecProvider {
    val sealedClassModel =
        ClassModel.builder(ChangeAction::class.java)
            .discriminatorKey("action")
            .enableDiscriminator(true)
            .build()

    val actionModels = map { (action, discriminator) ->
        ClassModel.builder(action)
            .discriminator(discriminator)
            .build()
    }
        .toTypedArray()

    return PojoCodecProvider.builder()
        .register(sealedClassModel)
        .register(*actionModels)
        .build()
}

private fun String?.blankToNull(): String? = if (isNullOrBlank()) null else this
