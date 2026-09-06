package com.judge.worker.executor.sandbox;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Path;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.logging.Logger;

@Service
public class WarmPoolManager {
    private static final Logger log = Logger.getLogger(WarmPoolManager.class.getName());
    
    // Simple fixed pool size for the experiment
    private static final int POOL_SIZE = 5; 
    private final BlockingQueue<String> cppContainers = new ArrayBlockingQueue<>(POOL_SIZE);

    @PostConstruct
    public void initPool() {
        log.info("Initializing warm container pool with " + POOL_SIZE + " containers...");
        for (int i = 0; i < POOL_SIZE; i++) {
            try {
                // Start a detached container running sleep infinity
                Process p = new ProcessBuilder(
                        "docker", "run", "-d", "--rm",
                        "--network", "none",
                        "gcc:13.2-bookworm",
                        "sleep", "infinity"
                ).start();
                
                try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String containerId = r.readLine();
                    if (containerId != null && !containerId.isBlank()) {
                        containerId = containerId.trim();
                        // Create the sandbox directory since we are not using volume mounts
                        new ProcessBuilder("docker", "exec", containerId, "mkdir", "-p", "/sandbox").start().waitFor();
                        cppContainers.add(containerId);
                    }
                }
                p.waitFor();
            } catch (Exception e) {
                log.severe("Failed to start warm container: " + e.getMessage());
            }
        }
        log.info("Warm pool ready: " + cppContainers.size() + " containers");
    }

    public String acquireCppContainer() throws InterruptedException {
        // Blocks until a container is available
        return cppContainers.take();
    }

    public void releaseCppContainer(String containerId) {
        try {
            // Clean up the sandbox dir inside the container before returning to pool.
            // Note (Isolation Tradeoff): Reusing containers trades isolation for throughput.
            // Even with rm -rf, leftover env vars, tmpfs files, or rogue background processes
            // could persist. A production system would need a stronger reset (e.g. namespace snapshotting)
            // or destroy-and-recreate every K uses.
            new ProcessBuilder("docker", "exec", containerId, "sh", "-c", "rm -rf /sandbox/*").start().waitFor();
            cppContainers.put(containerId);
        } catch (Exception e) {
            log.severe("Error cleaning container " + containerId + ": " + e.getMessage());
        }
    }

    // Helper to safely copy user code into the container without shell injection risks
    public void copyToContainer(String containerId, Path localFile) throws Exception {
        // Safe: Uses docker cp directly, bypassing shell parsing of the untrusted code content
        new ProcessBuilder("docker", "cp", localFile.toString(), containerId + ":/sandbox/" + localFile.getFileName())
                .start().waitFor();
    }

    @PreDestroy
    public void destroyPool() {
        for (String id : cppContainers) {
            try {
                new ProcessBuilder("docker", "kill", id).start();
            } catch (IOException ignored) {}
        }
    }
}
