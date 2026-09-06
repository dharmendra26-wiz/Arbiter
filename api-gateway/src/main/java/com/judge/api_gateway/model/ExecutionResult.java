package com.judge.api_gateway.model;

public record ExecutionResult(
        String verdict,
        String stdout,
        String stderr,
        int executionTimeMs
) {}