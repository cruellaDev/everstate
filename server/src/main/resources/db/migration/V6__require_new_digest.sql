-- Preserve existing legacy rows without claiming retroactive integrity.
CREATE FUNCTION require_new_journal_digest() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.digest_version IS NULL OR NEW.previous_digest IS NULL OR NEW.digest IS NULL THEN
        RAISE EXCEPTION 'New journal entries require a digest' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER journal_require_digest BEFORE INSERT ON journal_entries
FOR EACH ROW EXECUTE FUNCTION require_new_journal_digest();
