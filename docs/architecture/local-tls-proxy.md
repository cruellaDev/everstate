# Optional local TLS proxy

Requires Docker Compose supporting !reset (2.24.4 or later recommended), OpenSSL and curl. Start the database and initialize the runtime role as in container-quickstart.md. Set TLS_CERT_DIR to an absolute directory outside the repository containing cert.pem and key.pem. For local testing only:

    export TLS_CERT_DIR="$(mktemp -d)"
    openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj /CN=localhost -addext 'subjectAltName=IP:127.0.0.1' -keyout "$TLS_CERT_DIR/key.pem" -out "$TLS_CERT_DIR/cert.pem"
    docker compose -f compose.yaml -f compose.app.yaml -f compose.proxy.yaml up -d --build
    curl --cacert "$TLS_CERT_DIR/cert.pem" https://127.0.0.1:8443/v1/journal/installation/one

Expected unauthenticated response: 401. Never disable certificate verification. Only proxy port 8443 is published, on loopback. Use all three Compose files for shutdown. Protect the private key and do not commit it.

NGINX terminates TLS 1.2/1.3, buffers request bodies, limits body size to 2 MiB, applies per-source-IP 10 requests/sec with burst 20 and 16 concurrent connections, and configures header/body/upstream timeouts. Limits are provisional, per instance and per IP, not tenant quotas or distributed rate limiting. Timeouts are inactivity limits, not absolute deadlines. Container network peers and Docker administrators remain trusted; internal traffic is not TLS. No public exposure is approved. Production certificate management, network isolation, load testing, dependency/image review and independent security review remain necessary.
