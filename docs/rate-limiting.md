# API rate limiting

Opt in with bank.rate-limit.enabled=true. Default quota is 120 requests per minute per remote address, with at most 10000 tracked addresses per fixed minute. Configure bank.rate-limit.requests-per-minute and bank.rate-limit.max-clients. Requests exceeding quota or new addresses beyond capacity receive HTTP 429 and Retry-After: 60.

The servlet filter covers /api/* before authentication. It uses the servlet remote address, not untrusted forwarding headers. Behind a reverse proxy, configure trusted address handling at the deployment boundary. Shared NAT users share a quota. The limiter is process-local, resets on restart, and allows bursts at minute boundaries. Use a trusted distributed gateway for production multi-instance limits and denial-of-service protection. Account-specific login lockout is a separate upcoming feature.
