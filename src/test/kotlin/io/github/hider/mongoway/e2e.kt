package io.github.hider.mongoway

import io.github.hider.mongoway.errors.StartupException
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.shell.core.command.CommandExecutionException
import org.springframework.shell.core.command.CommandNotFoundException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs


@SpringBootTest(
    useMainMethod = SpringBootTest.UseMainMethod.ALWAYS,
    classes = [MongoWayApplication::class],
    properties = [
        "spring.shell.interactive.enabled=false",
        "spring.profiles.active=shell",
    ],
    args = []
)
@ExtendWith(OutputCaptureExtension::class)
class E2E1 {

    @Test
    fun `no args`(output: CapturedOutput) {
        assertThat(output.lines()).contains(
            "AVAILABLE COMMANDS",
            "Built-In Commands",
            "MongoWay",
            "\tupdate: Execute change sets in the change log(s) against the database.",
        )
    }

    @Test
    fun `built in version`(
        output: CapturedOutput,
        @Value("#{buildProperties.version}") version: String
    ) {
        main(arrayOf("version"))
        assertThat(output.out.trimEnd().lines())
            .last()
            .isEqualTo("Version: $version")
        assertThat(output.err).isEmpty()
    }
}

@ExtendWith(OutputCaptureExtension::class)
class E2E2 {

    @Test
    fun `wrong database`(output: CapturedOutput) {

        assertThrows<CommandExecutionException> {
            main(arrayOf("update", "mongodb://localhost:8080/test", "changelog.json"))
        }

        assertThat(output.err).startsWith(
            "\u001B[30;41;1m Error \u001B[0m Unable to connect to the MongoDB database. Ensure the specified server is running and accessible on your network. "
        )
    }

    @Test
    fun `usage error`(output: CapturedOutput) {
        assertThrows<StartupException> {
            main(arrayOf("validate", "\t"))
        }.also {
            assertEquals(
                "Invalid usage. See 'validate --help' for help.",
                it.message
            )
        }
        assertThat(output.out.trimEnd().lines())
            .contains(
                "The following 1 profile is active: \"shell\"",
            ).endsWith(
                "The following constraints were not met:",
                "\t--changelogPath: must not be blank",
            )
        assertThat(output.err).isEqualTo(
            "[30;41;1m Error [0m Invalid usage. See 'validate --help' for help." + System.lineSeparator()
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["foo", "download file"])
    fun `no such command`(input: String) {
        val args = input.split(" ").toTypedArray()
        assertThrows<StartupException> {
            main(args)
        }.also {
            assertIs<CommandNotFoundException>(it.cause)
            assertEquals(
                "No such command \u001B[3m${args.first()}\u001B[0m. See 'help' for the available commands.",
                it.message
            )
        }
    }

    companion object {
        @JvmStatic
        @BeforeAll
        fun setup() {
            System.setProperty("spring.shell.interactive.enabled", "false")
            System.setProperty("spring.profiles.active", "shell")
        }

        @JvmStatic
        @AfterAll
        fun teardown() {
            System.clearProperty("spring.profiles.active")
            System.clearProperty("spring.shell.interactive.enabled")
        }
    }
}
