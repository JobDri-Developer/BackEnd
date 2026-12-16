-- Older API versions update only completed. Preserve explicit timestamps from newer writers.
CREATE OR REPLACE FUNCTION sync_job_application_task_completion() RETURNS trigger
LANGUAGE plpgsql AS '
BEGIN
    IF NOT NEW.completed THEN
        NEW.completed_at := NULL;
    ELSIF NEW.completed_at IS NULL OR NEW.completed_at IS NOT DISTINCT FROM OLD.completed_at THEN
        NEW.completed_at := clock_timestamp();
    END IF;
    RETURN NEW;
END;
';

CREATE OR REPLACE TRIGGER sync_job_application_task_completion
BEFORE UPDATE OF completed ON job_application_tasks
FOR EACH ROW WHEN (OLD.completed IS DISTINCT FROM NEW.completed)
EXECUTE FUNCTION sync_job_application_task_completion();
