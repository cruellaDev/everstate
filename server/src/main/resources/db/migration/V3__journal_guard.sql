CREATE FUNCTION reject_journal_mutation() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Journal history is append-only' USING ERRCODE = '55000';
END;
$$;

CREATE TRIGGER journal_no_mutation
BEFORE UPDATE OR DELETE OR TRUNCATE ON journal_entries
FOR EACH STATEMENT EXECUTE FUNCTION reject_journal_mutation();
