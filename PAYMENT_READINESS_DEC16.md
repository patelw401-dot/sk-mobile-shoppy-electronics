# Live payment readiness — 16 December 2026

Read-only production investigation: three pending calls returned 409 because Firestore returned 429; one start conflict was unclassified. One webhook returned 401 with signature header present. No live payment was initiated. A header alone does not prove authenticity.

## Before enabling prepaid-only COD restrictions

- Inspect Firestore usage/quota and determine whether 429 is quota exhaustion or transient throttling. Reduce nonessential reads and wait for quota recovery. Do not retry in a tight loop, create new payment sessions, clear locks or change billing without approval. The new response is a temporary 503, not a successful pending check.
- In Razorpay Live dashboard, inspect the failed delivery for the exact production webhook URL and event time. Confirm the endpoint is enabled and uses the same dedicated webhook secret as the production Worker binding, not the API secret. Neither secret belongs in GitHub, chats, or screenshots.
- For a mismatch, owner approves coordinated rotation in both dashboards via secret inputs; keep checkout safe during rollout. Never disable HMAC verification, accept an invalid signature, or reuse the API key secret. Old retries can be signed with the previous secret; follow Razorpay's official retry/rotation procedure.
- Verify delivery with an authentic signed event and check response, capture, fulfillment and idempotency. Do not trigger a second charge if an existing payment is pending.
- Check a normal customer's live payment and order confirmation, reconcile any existing pending session, and verify the settlement separately.
- PR #50 stays unmerged until online checkout actually works, customer backfill/rollout is reviewed, and the protected Firestore rules and backend can be deployed in a coordinated order.

The fixes here improve diagnostics, preserve pending sessions, and surface rate limiting. They do not raise Firebase quota or prove production webhook secrets match. No live environment changes were made.
