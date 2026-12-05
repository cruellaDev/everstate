-- Run as migration owner after creating a dedicated LOGIN role named everstate_runtime.
-- The runtime role must not own objects, inherit owner privileges, or be superuser.
BEGIN;
DO $
DECLARE runtime pg_roles%ROWTYPE;
BEGIN
 SELECT * INTO STRICT runtime FROM pg_roles WHERE rolname='everstate_runtime';
 IF NOT runtime.rolcanlogin OR runtime.rolsuper OR runtime.rolcreatedb OR runtime.rolcreaterole
    OR runtime.rolinherit OR runtime.rolreplication OR runtime.rolbypassrls
    OR EXISTS (SELECT 1 FROM pg_auth_members WHERE member=runtime.oid)
    OR EXISTS (SELECT 1 FROM pg_shdepend WHERE refclassid='pg_authid'::regclass
               AND refobjid=runtime.oid AND deptype='o') THEN
  RAISE EXCEPTION 'Unsafe runtime role';
 END IF;
END $;
REVOKE CREATE ON SCHEMA public FROM PUBLIC, everstate_runtime;
REVOKE ALL ON flyway_schema_history FROM PUBLIC, everstate_runtime;

REVOKE ALL ON projects, api_keys, resource_heads, journal_entries FROM PUBLIC;
REVOKE ALL ON projects, api_keys, resource_heads, journal_entries FROM everstate_runtime;
GRANT USAGE ON SCHEMA public TO everstate_runtime;
GRANT SELECT ON projects TO everstate_runtime;
GRANT SELECT ON api_keys TO everstate_runtime;
GRANT SELECT, INSERT, UPDATE(version) ON resource_heads TO everstate_runtime;
GRANT SELECT, INSERT ON journal_entries TO everstate_runtime;
COMMIT;
