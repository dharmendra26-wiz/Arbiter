package com.judge.api_gateway.model;

public record ExecutionRequest(
        String code,
        String language,
        String stdin,
        int timeLimitMs,
        int memoryLimitMb
) {}