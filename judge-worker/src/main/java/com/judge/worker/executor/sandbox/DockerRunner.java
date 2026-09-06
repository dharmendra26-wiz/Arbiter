package com.judge.worker.executor.sandbox;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.file.Path;
import java.util.List;

public class DockerRunner {

    /**
     * containerStartMs: wall time from `docker run` command launch to the moment
     *                   the process produces its first byte of output (stdout or stderr).
     *                   This is the Docker cold-start cost — image layer loading,
     *                   namespace/cgroup setup, process spawn inside the container.
     *
     * processMs:        wall time from first byte of output to process exit.
     *                   This is the actual work done inside the container (compile or run).
     *
     * totalMs:          containerStartMs + processMs — full wall clock for the docker run call.
     */
    public record RunResult(int exitCode, String stdout, String stderr,
                            long containerStartMs, long processMs, long totalMs) {}

    public static RunResult run(List<String> dockerArgs, Path workDir) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder();
        pb.command(dockerArgs);
        pb.directory(workDir.toFile());

        long cmdStart = System.currentTimeMillis();
        Process process = pb.start();

        // Read both streams on separate threads to prevent deadlock
        StringBuilder stdoutBuf = new StringBuilder();
        StringBuilder stderrBuf  = new StringBuilder();
        long[] firstByteMs = {-1};

        Thread stdoutThread = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (firstByteMs[0] == -1) firstByteMs[0] = System.currentTimeMillis();
                    stdoutBuf.append(line).append("\n");
                }
            } catch (IOException ignored) {}
        });

        Thread stderrThread = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(process.getErrorStream()))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (firstByteMs[0] == -1) firstByteMs[0] = System.currentTimeMillis();
                    stderrBuf.append(line).append("\n");
                }
            } catch (IOException ignored) {}
        });

        stdoutThread.start();
        stderrThread.start();

        int exitCode = process.waitFor();
        stdoutThread.join();
        stderrThread.join();

        long cmdEnd = System.currentTimeMillis();
        long totalMs = cmdEnd - cmdStart;

        // If container produced no output at all (e.g. CE with empty stderr),
        // treat the entire duration as container startup.
        long startMs = (firstByteMs[0] == -1) ? totalMs : (firstByteMs[0] - cmdStart);
        long procMs  = (firstByteMs[0] == -1) ? 0       : (cmdEnd - firstByteMs[0]);

        return new RunResult(exitCode, stdoutBuf.toString(), stderrBuf.toString(),
                             startMs, procMs, totalMs);
    }
}
