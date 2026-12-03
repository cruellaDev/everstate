-- Run as migration owner after creating a dedicated LOGIN role named everstate_runtime.
-- The runtime role must not own objects, inherit owner privileges, or be superuser.
BEGIN;
REVOKE ALL ON projects, api_keys, resource_heads, journal_entries FROM PUBLIC;
REVOKE ALL ON projects, api_keys, resource_heads, journal_entries FROM everstate_runtime;
GRANT USAGE ON SCHEMA public TO everstate_runtime;
-- PostgreSQL row locking requires UPDATE privilege on at least one column.
GRANT SELECT, UPDATE(id) ON projects TO everstate_runtime;
GRANT SELECT ON api_keys TO everstate_runtime;
GRANT SELECT, INSERT, UPDATE(version) ON resource_heads TO everstate_runtime;
GRANT SELECT, INSERT ON journal_entries TO everstate_runtime;
COMMIT;
