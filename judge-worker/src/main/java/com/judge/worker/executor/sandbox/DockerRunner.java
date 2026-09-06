package com.judge.worker.executor.sandbox;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Path;
import java.util.List;

public class DockerRunner {

    /**
     * Prefix injected at the start of compile commands so we can detect the exact
     * moment the container is up and the shell is running — before the real tool runs.
     *
     * The compile command becomes: sh -c "echo __READY__; g++ ..."
     *
     * Timing split:
     *   containerStartMs = time from `docker run` to this beacon line appearing on stdout
     *   processMs        = time from beacon to process exit (= actual g++ or javac time)
     *
     * For execute commands the beacon is not needed — the program's own stdout
     * serves as the first-byte signal, which is a good proxy for execution start.
     */
    public static final String READY_BEACON = "__READY__";

    /**
     * containerStartMs: wall time from `docker run` to first meaningful output.
     *                   For compile: time to READY_BEACON (pure cold-start).
     *                   For execute: time to first byte of program output.
     * processMs:        time from that signal to process exit (actual tool/program work).
     * totalMs:          containerStartMs + processMs (full wall clock).
     */
    public record RunResult(int exitCode, String stdout, String stderr,
                            long containerStartMs, long processMs, long totalMs) {}

    public static RunResult run(List<String> dockerArgs, Path workDir) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder();
        pb.command(dockerArgs);
        pb.directory(workDir.toFile());

        long cmdStart = System.currentTimeMillis();
        Process process = pb.start();

        StringBuilder stdoutBuf = new StringBuilder();
        StringBuilder stderrBuf  = new StringBuilder();
        long[] firstSignalMs = {-1};  // fires on beacon line OR first real output line

        Thread stdoutThread = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (firstSignalMs[0] == -1) firstSignalMs[0] = System.currentTimeMillis();
                    if (!line.equals(READY_BEACON)) {   // filter beacon from real output
                        stdoutBuf.append(line).append("\n");
                    }
                }
            } catch (IOException ignored) {}
        });

        Thread stderrThread = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(process.getErrorStream()))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (firstSignalMs[0] == -1) firstSignalMs[0] = System.currentTimeMillis();
                    stderrBuf.append(line).append("\n");
                }
            } catch (IOException ignored) {}
        });

        stdoutThread.start();
        stderrThread.start();

        int exitCode = process.waitFor();
        stdoutThread.join();
        stderrThread.join();

        long cmdEnd  = System.currentTimeMillis();
        long totalMs = cmdEnd - cmdStart;
        long startMs = (firstSignalMs[0] == -1) ? totalMs : (firstSignalMs[0] - cmdStart);
        long procMs  = (firstSignalMs[0] == -1) ? 0       : (cmdEnd - firstSignalMs[0]);

        return new RunResult(exitCode, stdoutBuf.toString(), stderrBuf.toString(),
                             startMs, procMs, totalMs);
    }
}
