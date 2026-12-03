# Canonical payload prototype

Binary tags: null=0, false=1, true=2, string=3, decimal=4, array=5, object=6. Strings use four-byte big-endian UTF-8 byte length; arrays and objects use four-byte element counts. Object keys sort by UTF-16 code units, arrays retain order. Numbers use Java BigDecimal.stripTrailingZeros().toString(); zero is 0. Reject invalid Unicode and nesting beyond 100. No Unicode normalization. Example {"a":1}: 06000000010000000161040000000131.

Use exact decimal parsing from persisted JSONB, not floating-point conversion. Before integration, verify PostgreSQL round trips, duplicate-key policy, numeric exponent limits, timestamp framing and independent vectors. This is an Everstate-specific encoding, not RFC 8785. No stored hashes yet.
