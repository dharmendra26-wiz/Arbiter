package com.judge.api_gateway.controller;

import com.judge.api_gateway.entity.Submission;
import com.judge.api_gateway.model.ExecutionRequest;
import com.judge.api_gateway.repository.SubmissionRepository;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class ExecutionController {

    private final SubmissionRepository repository;
    private final StringRedisTemplate redisTemplate;

    public ExecutionController(SubmissionRepository repository, StringRedisTemplate redisTemplate) {
        this.repository = repository;
        this.redisTemplate = redisTemplate;
    }

    @PostMapping("/execute")
    public ResponseEntity<Map<String, Long>> submitCode(@RequestBody ExecutionRequest request) {
        Submission sub = new Submission();
        sub.setSourceCode(request.code());
        sub.setLanguage(request.language());
        sub.setStatus("PENDING");

        sub = repository.save(sub);

        redisTemplate.opsForList().leftPush("submission_queue", sub.getId().toString());

        return ResponseEntity.accepted().body(Map.of("submissionId", sub.getId()));
    }


    @GetMapping("/submissions/{id}")
    public ResponseEntity<Submission> getSubmission(@PathVariable Long id) {
        return repository.findById(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }
}