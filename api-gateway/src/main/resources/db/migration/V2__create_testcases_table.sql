CREATE TABLE test_cases (
    id BIGSERIAL PRIMARY KEY,
    problem_id BIGINT NOT NULL,
    input_data TEXT NOT NULL,
    expected_output TEXT NOT NULL,
    is_hidden BOOLEAN DEFAULT FALSE
);
INSERT INTO test_cases (problem_id, input_data, expected_output, is_hidden)
VALUES
(1, '15 25', '40', false),
(1, '100 -50', '50', true);