package com.judge.api_gateway.executor;

import com.judge.api_gateway.executor.sandbox.DockerRunner;
import com.judge.api_gateway.model.CompileResult;
import com.judge.api_gateway.model.ExecutionResult;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

@Component("cpp")
public class CppExecutor implements LanguageExecutor {

    @Override
    public CompileResult compile(Path sourceFile, Path workDir) {
        try {
            List<String> cmd = List.of(
                    "docker", "run", "--rm",
                    "--network", "none",
                    "-v", workDir.toAbsolutePath() + ":/sandbox",
                    "gcc:13.2-bookworm",
                    "g++", "-O2", "-std=c++17", "-o", "/sandbox/solution", "/sandbox/solution.cpp"
            );
            DockerRunner.RunResult result = DockerRunner.run(cmd, workDir);
            return new CompileResult(result.exitCode(), result.stderr());
        } catch (IOException | InterruptedException e) {
            return new CompileResult(1, e.getMessage());
        }
    }

    @Override
    public ExecutionResult execute(Path workDir, String stdin, int timeLimitMs, int memoryLimitMb) {
        try {
            // Write stdin to a file so we can pipe it into the container
            Path inputFile = workDir.resolve("input.txt");
            java.nio.file.Files.writeString(inputFile, stdin);

            List<String> cmd = List.of(
                    "docker", "run", "--rm",
                    "--network", "none",
                    "--memory", memoryLimitMb + "m",
                    "--cpus", "1",
                    "--init",
                    "-v", workDir.toAbsolutePath() + ":/sandbox",
                    "gcc:13.2-bookworm",
                    "sh", "-c",
                    "timeout " + (timeLimitMs / 1000) + "s /sandbox/solution < /sandbox/input.txt"
            );

            DockerRunner.RunResult result = DockerRunner.run(cmd, workDir);
            String verdict = classifyVerdict(result.exitCode(), result.stdout(), "");
            return new ExecutionResult(verdict, result.stdout(), result.stderr(), (int) result.elapsedMs());

        } catch (IOException | InterruptedException e) {
            return new ExecutionResult("RE", "", e.getMessage(), 0);
        }
    }

    private String classifyVerdict(int exitCode, String stdout, String expected) {
        if (exitCode == 124) return "TLE";   // killed by timeout command
        if (exitCode == 137) return "MLE";   // killed by OOM (128 + SIGKILL)
        if (exitCode != 0)   return "RE";    // any other nonzero = runtime error
        return "AC";                         // exit 0 — output comparison comes later
    }
}