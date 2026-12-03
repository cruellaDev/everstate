-- Runtime role is provisioned separately before migration in packaged deployments.
DO $$
BEGIN
 IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'everstate_runtime') THEN
  GRANT USAGE ON SCHEMA public TO everstate_runtime;
  GRANT SELECT ON projects, api_keys TO everstate_runtime;
  GRANT SELECT, INSERT, UPDATE(version) ON resource_heads TO everstate_runtime;
  GRANT SELECT, INSERT ON journal_entries TO everstate_runtime;
 END IF;
END $$;
