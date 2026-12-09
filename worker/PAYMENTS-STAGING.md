# Test payment implementation (work in progress)

This change is disabled unless the Worker has `ENABLE_TEST_PAYMENTS=true`, the staging orders switch is on, the exact staging Firebase project and database are configured, and the Razorpay key ID has the test prefix. Never enable it in production. No secrets belong in this repository.

The server creates a stock-reserving order with payment method `Razorpay Test` and status `Payment Pending`. An authenticated owner calls `/payments/create` with the order ID; the amount comes from the order. `/payments/verify` takes `orderId`, `paymentId` and `signature`. Only a valid signature and a matching captured provider payment transitions the order to `Order Placed`. Capture is not bank settlement.

This is not ready to deploy: there is no Android checkout, automated expiry, refund/cancellation workflow or operator reconciliation procedure. In particular, an ambiguous order-creation response intentionally prevents another create request, and pending orders retain stock. Test-mode order cancellation is disabled. Do not turn on the payment flag until these issues are addressed and the full staging flow has been tested.
