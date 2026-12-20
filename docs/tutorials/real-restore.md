# Tutorial: a real customer-database restore, reviewed with Everstate

This tutorial uses a **real PostgreSQL backup and logical restore** (`pg_dump` / `pg_restore`) of a separate customer database. The Quickstart demo (`examples/installation-recovery/demo.sh`) instead sends a **modelled** old snapshot and restores nothing. Both remain available.

Development only, on loopback. Everstate records what your application tells it. It does **not** make external work run exactly once, and it does not repair anything by itself.

## 0. Prerequisites

1. Follow `docs/quickstart.md` up to `provision-local.sh`, so the server is running on `127.0.0.1:8080`. If you moved it to another port (quickstart, "Ports already in use"), export `BASE_URL` first.
2. Put the printed key in `TOKEN` in your shell. The tutorial uses a fresh project.
3. The customer database below is a second container. It is not the Everstate journal database and is never restored into it.

```sh
: "${TOKEN:?set TOKEN to the key printed by provision-local.sh}"
BASE_URL="${BASE_URL:-http://127.0.0.1:8080}"
CUSTOMER=everstate-tutorial-customer
docker run -d --name "$CUSTOMER" -e POSTGRES_USER=app -e POSTGRES_DB=app \
  -e POSTGRES_PASSWORD="$(openssl rand -hex 12)" \
  postgres:17-alpine@sha256:cc4e2396139bef278ab10859a6c70354cdf388d845381a01ca0aadce12f104c0 >/dev/null
until docker exec "$CUSTOMER" pg_isready -U app -h 127.0.0.1 >/dev/null 2>&1; do sleep 1; done; sleep 1
sql() { docker exec -i "$CUSTOMER" psql -X -qAt -U app -d app -v ON_ERROR_STOP=1 -c "$1"; }
append() { curl --fail-with-body -sS -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' -d "$1" "$BASE_URL/v1/journal"; echo; }
```

## 1. Record state from your application

The application writes its own row and then appends the same change to Everstate. A real application persists the append request, including its idempotency key, before sending it. Then a lost response can be retried with the identical request.

```sh
sql "CREATE TABLE installations(id text PRIMARY KEY, version bigint NOT NULL, status text NOT NULL)"
sql "INSERT INTO installations VALUES ('a', 1, 'ACTIVE')"
append '{"resourceType":"installation","resourceId":"a","expectedVersion":0,"idempotencyKey":"a-1","operation":"REGISTERED","payload":{"status":"ACTIVE"}}'
```

## 2. Back up the customer database

```sh
docker exec "$CUSTOMER" pg_dump -U app -d app -Fc -f /tmp/backup.dump
```

## 3. Later changes

```sh
sql "INSERT INTO installations VALUES ('b', 1, 'ACTIVE')"
append '{"resourceType":"installation","resourceId":"b","expectedVersion":0,"idempotencyKey":"b-1","operation":"REGISTERED","payload":{"status":"ACTIVE"}}'
sql "UPDATE installations SET version = 2, status = 'REVOKED' WHERE id = 'a'"
append '{"resourceType":"installation","resourceId":"a","expectedVersion":1,"idempotencyKey":"a-2","operation":"REVOKED","payload":{"status":"REVOKED"}}'
```

## 4. Restore the customer database (the incident)

```sh
docker exec "$CUSTOMER" pg_restore -U app -d app --clean --if-exists /tmp/backup.dump
sql "SELECT id, version, status FROM installations ORDER BY id"   # a|1|ACTIVE  — b is gone, a is active again
```

## 5. Ask Everstate what differs

Send the rows the application treats as **present (active)**. A journal head named `REVOKED` or `DELETED` means "must be absent", so any row you send for it is reported, even an identical one (see `docs/architecture/reconciliation.md`). If your table keeps revoked rows, filter them out as shown here.

`COMPLETE` + `WATERMARK` asserts that this is the whole table, taken at a known boundary. The application stays quiet while you compare. Everstate cannot verify either claim.

```sh
snapshot() { sql "SELECT json_build_object('resourceType','installation',
  'snapshotContext', json_build_object('completeness','COMPLETE','consistency','WATERMARK','watermark','$1'),
  'resources', coalesce(json_agg(json_build_object('resourceId',id,'version',version,'payload',json_build_object('status',status)) ORDER BY id), '[]'))
  FROM installations WHERE status <> 'REVOKED'"; }
snapshot restored-backup > /tmp/everstate-snapshot.json
curl --fail-with-body -sS -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  --data-binary @/tmp/everstate-snapshot.json "$BASE_URL/v1/journal/reconcile/report" > /tmp/everstate-report.json
python3 -c 'import json; r=json.load(open("/tmp/everstate-report.json")); print(r["counts"]); [print(i["difference"]["resourceId"], i["difference"]["kind"], "-", i["guidance"]) for i in r["items"]]'
```

Expected:

- `a REVOKED_OR_DELETED_PRESENT`: the restore brought back an installation that was revoked after the backup. Never reactivate it automatically.
- `b MISSING_FROM_SNAPSHOT`: a registration made after the backup is missing from the restored data.

## 6. Decide, then repair the customer database yourself

Everstate only reports. These decisions belong to the operator:

- `a`: the journal shows a revocation after the backup. Re-apply the revocation, because reactivating access is the dangerous direction.
- `b`: before re-creating it, confirm with an authoritative source that the installation really exists, for example the agent checking in. The journal is evidence of what your application recorded, not proof of the external world.

```sh
sql "UPDATE installations SET version = 2, status = 'REVOKED' WHERE id = 'a'"
sql "INSERT INTO installations VALUES ('b', 1, 'ACTIVE')"   # only after confirming b with its authoritative source
```

## 7. Re-verify

```sh
snapshot after-repair > /tmp/everstate-snapshot.json
curl --fail-with-body -sS -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  --data-binary @/tmp/everstate-snapshot.json "$BASE_URL/v1/journal/reconcile/report" \
  | python3 -c 'import json,sys; r=json.load(sys.stdin); print("differences:", len(r["items"]), r["snapshotAssessment"])'
for id in a b; do curl --fail-with-body -sS -H "Authorization: Bearer $TOKEN" "$BASE_URL/v1/journal/installation/$id/integrity"; echo; done
```

Expected:
- `differences: 0 CALLER_ASSERTED`.
- `"status":"VALID"` for both chains.

Zero differences means the snapshot you **declared** complete matches the journal heads. It does not prove that the journal holds every event: writes that never reached Everstate cannot appear.

## Clean up

```sh
docker rm -f "$CUSTOMER" >/dev/null; rm -f /tmp/everstate-snapshot.json /tmp/everstate-report.json
```

## What this tutorial did not show

- Point-in-time recovery, failover or loss of the commit acknowledgement.
- Restoring the Everstate journal itself.
- Retaining checkpoints independently; see `docs/architecture/checkpoints.md`.
- External job replay. See the Kotlin `ExecutionRecovery` example for unknown outcomes, where the rule is: retry only the journal append, never the external job.
