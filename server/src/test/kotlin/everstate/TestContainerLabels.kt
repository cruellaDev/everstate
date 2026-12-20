package everstate

import com.github.dockerjava.api.command.CreateContainerCmd
import org.testcontainers.core.CreateContainerCmdModifier

/** Records the owning JVM on every test container, so scripts/clean-test-containers.sh removes only what a dead run left. */
class TestContainerLabels : CreateContainerCmdModifier {
    override fun modify(cmd: CreateContainerCmd): CreateContainerCmd = cmd.withLabels((cmd.labels ?: emptyMap()) + owner)

    private companion object {
        // The same command as in the script, so both sides compare the same name.
        val host = ProcessBuilder("hostname").start().inputReader().use { it.readText().trim() }
        val owner = mapOf("dev.everstate.test.pid" to ProcessHandle.current().pid().toString(), "dev.everstate.test.host" to host)
    }
}
