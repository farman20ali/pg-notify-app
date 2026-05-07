-- DB initialization for pg-notify-app
-- Creates a sample users table and triggers LISTEN/NOTIFY events

CREATE TABLE IF NOT EXISTS users (
  id bigserial PRIMARY KEY,
  name text NOT NULL,
  email text
);

-- Function to notify on changes using pg_notify with JSON payload
CREATE OR REPLACE FUNCTION notify_update() RETURNS trigger AS $$
DECLARE
  payload text;
BEGIN
  -- Build a JSON payload containing the table, action and row data
  payload := json_build_object(
    'table', TG_TABLE_NAME,
    'action', TG_OP,
    'data', CASE
        WHEN TG_OP = 'DELETE' THEN row_to_json(OLD)
        ELSE row_to_json(NEW)
    END
  )::text;

  PERFORM pg_notify('user_events', payload);
  RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- Trigger: call notify_update after insert or update
DROP TRIGGER IF EXISTS users_notify_trigger ON users;
CREATE TRIGGER users_notify_trigger
AFTER INSERT OR UPDATE OR DELETE ON users
FOR EACH ROW EXECUTE PROCEDURE notify_update();

/*
DO $$
DECLARE
    counter INT := 1;
BEGIN
    WHILE counter <= 100 LOOP
        
        INSERT INTO public.users ("name", email)
        VALUES (
            'ali_' || counter,
            'ali' || counter || '@gmail.com'
        );

        counter := counter + 1;
    END LOOP;
END $$;
*/