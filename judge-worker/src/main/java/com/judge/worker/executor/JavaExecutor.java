package com.judge.worker.executor;

import com.judge.worker.executor.sandbox.DockerRunner;
import com.judge.worker.model.CompileResult;
import com.judge.worker.model.ExecutionResult;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

@Component("java")
public class JavaExecutor implements LanguageExecutor {
    private static final String IMAGE = "eclipse-temurin:21-jdk-alpine";

    @Override
    public CompileResult compile(String sandboxId, Path sourceFile, Path workDir) {
        try {
            List<String> cmd = List.of(
                    "docker", "run", "--rm",
                    "--network", "none",
                    "-v", workDir.toAbsolutePath() + ":/sandbox",
                    IMAGE,
                    "sh", "-c",
                    "echo " + DockerRunner.READY_BEACON + "; javac /sandbox/Solution.java"
            );
            DockerRunner.RunResult result = DockerRunner.run(cmd, workDir);
            return new CompileResult(result.exitCode(), result.stderr(),
                                     result.containerStartMs(), result.processMs(), result.totalMs());
        } catch (IOException | InterruptedException e) {
            return new CompileResult(1, e.getMessage(), 0, 0, 0);
        }
    }

    @Override
    public ExecutionResult execute(String sandboxId, Path workDir, String stdin, int timeLimitMs, int memoryLimitMb) {
        try {
            Path inputFile = workDir.resolve("input.txt");
            java.nio.file.Files.writeString(inputFile, stdin);

            int containerMemLimit = memoryLimitMb + 64;

            List<String> cmd = List.of(
                    "docker", "run", "--rm",
                    "--network", "none",
                    "--memory", containerMemLimit + "m",
                    "--cpus", "1",
                    "--init",
                    "-v", workDir.toAbsolutePath() + ":/sandbox",
                    IMAGE,
                    "sh", "-c",
                    "timeout " + (timeLimitMs / 1000) + "s java -cp /sandbox -Xmx" + memoryLimitMb + "m Solution < /sandbox/input.txt"
            );

            DockerRunner.RunResult result = DockerRunner.run(cmd, workDir);
            String verdict = classifyVerdict(result.exitCode());
            return new ExecutionResult(verdict, result.stdout(), result.stderr(),
                                       (int) result.totalMs(),
                                       result.containerStartMs(), result.processMs());

        } catch (IOException | InterruptedException e) {
            return new ExecutionResult("RE", "", e.getMessage(), 0, 0, 0);
        }
    }

    private String classifyVerdict(int exitCode) {
        if (exitCode == 124) return "TLE";
        if (exitCode == 137) return "MLE"; // OS killed container (usually metadata/native memory)
        if (exitCode != 0) return "RE";    // includes JVM OutOfMemoryError which exits with 1
        return "AC";
    }
}
