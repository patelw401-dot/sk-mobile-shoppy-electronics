# Critical operations release and recovery checklist

Status: candidate only. Do not merge or publish a combined release just because the build passes. Do not change the existing live Razorpay keys or replay payments.

## Six workstreams
1. Free delivery: PR #36 is already in main. Verify the same zero delivery fee on the cart, checkout, website, COD and online payment. Keep paid-delivery settings inactive.
2. Accounting: distinguish verified cash receipts, Razorpay captured amount, processed refunds on a capture cohort and unresolved refunds. Capture is not bank credit. The journal records settlement totals and fees manually after reviewing the actual bank statement; it does not update payment status or automatically match individual payments to a payout.
3. Cancellation: verify server acknowledgement and stored cancelled state, with stock released exactly once. Missing or invalid inventory blocks cancellation rather than silently losing stock. Gateway orders must use the payment-aware service; cancellation is not a refund confirmation.
4. Expenses: owner records actual operating expenses using unique references. Journal entries are immutable and retries use the same reference. Recorded margin is partial, not an audited net-profit figure. Missing costs, unrecorded entries, tax, disputed/returned orders and reconciliation gaps must be reviewed. Partial payments, corrections/reversals and period closing require further accounting design.
5. Repairs: record one full receipt and direct cost per delivered booking. Do not enter an estimate as income or enter the same parts costs again as general expenses.
6. Backup: encrypted mobile export includes financeEntries. The file is a limited, non-atomic export; it does not expose server-only payment collections to the client. Catalog recovery remains limited to missing products/categories and does not overwrite existing stock or financial data.

## Full cloud recovery — operational gate, not active from this PR
- Confirm exact project gen-lang-client-0232823199 and named Firestore database ai-studio-android-skmobile-a123a057-9048-4d09-88d8-cfb38e18df87 in Google Cloud console; confirm mode, region, billing and backup permissions.
- In Firestore > Disaster recovery, inspect existing backup schedules and the last successful backup. Read-only Cloud Shell alternatives:
  ```sh
  gcloud firestore backups schedules list --project=gen-lang-client-0232823199 --database=ai-studio-android-skmobile-a123a057-9048-4d09-88d8-cfb38e18df87
  gcloud firestore backups list --project=gen-lang-client-0232823199 --format="table(name,database,state)"
  ```
- Owner approves the backup costs and retention policy. Proposed: daily managed backup, seven-day retention to start; evaluate PITR and weekly retention separately. If a schedule already exists, review it instead of duplicating it. Verify a real completed backup, not just a saved schedule.
- Separately protect Firebase Auth accounts and Storage objects using authorized admin exports and private encrypted storage with limited IAM. Keep authentication export files and secrets out of GitHub, app backups and logs. Record recovery procedures for Firebase configuration, rules, indexes, Cloudflare/Vercel settings and signing material in a secure owner-controlled vault.
- Restore a backup only to a separate isolated database for a drill. No live clients, push notifications, order creation, payment APIs or webhooks may point at that database. Compare counts and sample records, including nested notifications, private payment sessions, receipts, refunds and finance entries. Reconcile actual Razorpay payments and stock independently before any future recovery/cutover. Never automatically replay an order or refund from a restored record.
- Full recovery remains incomplete until managed backup, protected Auth/Storage copies, and isolated restore drill are verified. No schedule, restore or paid resource has been created by this PR.

Official references: https://docs.cloud.google.com/firestore/native/docs/backups ; https://firebase.google.com/docs/auth/import-export-users-cli

## Combined release gates
- CI: Android compilation/unit tests, web build and finance tests, Firestore emulator rules and callable tests, Worker payment tests.
- Staging: owner/customer/guest access, immutable journal references, expense, delivered repair receipt/cost, rejected undelivered repair, capture vs settlement, cancellation by both clients, missing-stock failure, repeat cancellation; verify encrypted journal backup/preview and catalog-only restore compatibility.
- Cloud: confirm actual deployed Firestore rules and callable Functions, and exact production database. The new finance journal requires the new rules. Do not deploy older rules over production. Confirm current payment Worker settings before any backend changes; this PR does not require gateway configuration changes.
- Record the actual bank settlement separately after bank verification (scheduled user check: 15 Dec 2026, 13:00 IST).
- One combined production release only after outstanding gates are resolved. Do not distribute intermediate builds as the combined release. Do not claim full disaster recovery or audited net profit until verified.
