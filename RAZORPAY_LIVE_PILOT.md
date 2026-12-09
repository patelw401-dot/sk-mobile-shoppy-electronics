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
