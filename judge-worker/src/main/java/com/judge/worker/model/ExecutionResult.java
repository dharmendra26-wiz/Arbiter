package com.judge.worker.model;

public record ExecutionResult(
        String verdict,
        String stdout,
        String stderr,
        int executionTimeMs,
        long containerStartMs,
        long processMs
) {}
