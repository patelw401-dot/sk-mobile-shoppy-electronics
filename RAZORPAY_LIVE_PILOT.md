# Razorpay controlled live pilot (candidate only)

The existing Android application ID and production signing key must be preserved.
Do not uninstall the existing app or install a staging-signed APK over it.
No gateway keys, webhook secret or customer token belongs in GitHub or the APK.

## Before enabling any payment
- Verify all Worker, Android, Firestore rules and storefront CI checks for the final commit.
- Review and merge the payment pull request only after review, then use the normal production-signed Android release workflow. Verify the certificate matches the existing APK and the version code increases.
- Deploy the reviewed Firestore rules to the existing named production database; verify old COD/order flows.
- Upload and review the production Worker candidate. Keep both live switches false and preserve existing production order/push settings. Promote only the reviewed version. Verify COD before enabling checkout.
- Confirm Razorpay account is approved for live payments, the merchant bank account is verified, automatic capture is configured, and the applicable checkout/domain/app requirements are met.
- In the production Worker, securely configure RAZORPAY_KEY_ID (rzp_live_...), RAZORPAY_KEY_SECRET, and a distinct random RAZORPAY_WEBHOOK_SECRET. Use live-mode credentials only, never staging credentials. Add RAZORPAY_LIVE_UIDS as comma-separated production Firebase UIDs of approved pilot buyers.
- Configure the Razorpay live webhook for the production Worker /payments/live/webhook, payment.captured event, using the same webhook secret. Verify the exact Worker URL and webhook delivery. Refund status recovery uses an owner-initiated status lookup; refund webhook events are not implemented.
- Verify the current delivery pricing policy is free delivery (server currently computes zero delivery charge). Create a dedicated correctly priced pilot product with available stock. The pilot cap is ₹10 per order. Don't change the price of an existing sale item just to test.
- Enable ENABLE_RAZORPAY_LIVE_API only after the above checks; ENABLE_RAZORPAY_LIVE_CHECKOUT remains false. Confirm availability and authorization using approved accounts; then explicitly enable checkout.

## Live pilot checklist
1. On the upgraded existing APK, sign in with an approved production Firebase account.
2. Make one small ₹5–₹10 purchase; verify merchant dashboard capture, exact amount, receipt ID, customer order, stock decrement and admin order/payment status.
3. Verify closing checkout, failed payment, interruption, and recovery. Do not initiate another payment while a previous session is unresolved. Test recovery with the same account/device.
4. Verify repeated verification/webhook does not deduct stock twice or create a second order.
5. Cancel an eligible unshipped order, verify stock returns and refund required status. Owner explicitly requests full refund and checks gateway refund status, ID, and actual return to original method.
6. Verify actual settlement separately in Razorpay dashboard/bank, including fees and refund deductions. The application does not claim bank settlement based on capture.
7. Verify ordinary COD, order history, notifications, sales/accounting, and security rules. Disable new live checkout if any test fails. Keep live API/recovery and webhook available for outstanding payments; reconcile unresolved captures/refunds before removing keys or allowlisted users.

## Known limitations before wider rollout
- Partial refunds are not included. Stock-unavailable captured payments need owner reconciliation/refund by session ID; no automatic refund is initiated. Ambiguous gateway-order creation or refund requests stay locked until reconciled; never blindly repeat a gateway POST.
- Checkout currently retains the cart after verification; use order history, avoid repeat checkout, and clear it intentionally.
- Actual gateway capture, refund, bank settlement, release installation, webhook delivery, and quota behavior need device/dashboard testing. Mock tests do not prove these.
- Live enablement, pilot amount cap and allowlist must not be removed until the pilot passes and broader release is explicitly approved.

## APK and website payment readiness update
- Both clients use the production Worker and the same named Firestore database. The stable browser origin is https://sk-mobile-shoppy-live.vercel.app; do not allow arbitrary preview origins. The browser checks the server availability flag; no merchant secret or frontend rebuild is required to change that flag. The server live API and checkout flags remain false in source.
- A per-customer, mode-isolated server payment lock prevents creation of a second online gateway order while a new session is unresolved. Recover the same original session on either client. Recovery can resume a ready gateway order only after explicit confirmation of its amount; missing IDs are atomically closed. Historical sessions created before this lock was introduced require manual reconciliation before activation. Do not clear local recovery storage or remove pilot UIDs while payments are unresolved. Do not place a COD order for items in an unresolved online checkout; cross-device COD is not globally locked by this change.
- Website admin supports full refunds for cancelled captured orders and captured-but-unfulfilled sessions. Server verifies owner, receipt, amount, refund identity and eligibility. Confirm actual bank credit/settlement in Razorpay separately. No partial refunds or automatic refunds.
- Build and verify the final signed APK, website deployment and manually uploaded Worker candidate before installing/promoting. Check the existing live Worker variables and secret bindings before promotion, including background push; retain COD functionality and both live switches OFF. Do not publish a payment-enabled Worker until approval.
- After Razorpay approval, configure the key ID, key secret, distinct webhook secret, approved pilot UIDs, and exact webhook event and URL in secure dashboards. Verify automatic capture, public website access, owner-approved policies, and account settlement details. Enable API first, verify, then enable the ₹10-capped allowlisted checkout explicitly. Use separate ₹5–₹10 controlled pilot orders from APK and website; reconcile capture, stock, order, notifications, admin status, failure recovery, duplicate callbacks, eligible cancellation and full refund on each. Do not expand the cap or allowlist before sign-off.
- If any pilot check fails, disable new checkout but retain secure API and webhook access to recover outstanding transactions. Gateway, bank settlement, and actual deployment behavior cannot be proved by automated builds alone.
