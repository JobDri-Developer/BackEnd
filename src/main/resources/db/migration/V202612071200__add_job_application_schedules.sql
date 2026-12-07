ALTER TABLE job_applications
    ADD COLUMN IF NOT EXISTS applied_on DATE,
    ADD COLUMN IF NOT EXISTS result_announcement_on DATE,
    ADD COLUMN IF NOT EXISTS final_outcome VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (final_outcome IN ('PENDING', 'PASSED', 'REJECTED'));

CREATE TABLE IF NOT EXISTS job_application_interviews (
    id BIGSERIAL PRIMARY KEY,
    job_application_id BIGINT NOT NULL REFERENCES job_applications(id) ON DELETE CASCADE,
    interview_on DATE NOT NULL,
    interview_time TIME,
    round_label VARCHAR(100)
);

CREATE INDEX IF NOT EXISTS idx_job_application_interviews_application
    ON job_application_interviews (job_application_id, id);
