# SK Mobile Shoppy & Electronics

React/Vite storefront and admin panel, Kotlin Android app, and Firebase backend.

## Local checks

Use Node.js 22, Java 21, Android SDK 36, and the checked-in Gradle 9.3.1 wrapper. The Android module uses the store's Firebase configuration at `app/google-services.json`. Keep signing material and local Firebase configuration outside version control.

```sh
npm ci --prefix web
npm run build --prefix web
npm ci
npm ci --prefix functions
npx --yes firebase-tools@15.37.0 emulators:exec --only firestore --project demo-no-project 'npm test && node --test functions/orders.test.js'
./gradlew :app:testDebugUnitTest
```

## Checkout release

The callable Firebase backend creates checkout orders from live catalog prices. It reserves stock at order creation and restores stock on cancellation. Checkout offers payment on delivery or at pickup. Staff record payment separately in the web admin panel after receiving it.

Deploy `createStoreOrder`, `cancelStoreOrder`, and `createReelUpload` to the Firebase environment before releasing the matching web and Android clients. They use the named Firestore database configured in `firebase.json`. Firebase Functions deployment requires a project with Functions enabled and an authorized deploy identity. Check that each sellable product has a positive integer price and an accurate integer stock value. For existing reels that should remain public, set `isPublished` to true before the rules change.

Deploy the updated Firestore and Storage rules as part of the coordinated checkout cutover. Older Android APKs and older storefront builds write orders directly and cannot place or cancel orders after the rules are switched. Use a staging Firebase project to exercise the checkout, then coordinate the production cutover and client update. Avoid rolling back only the rules after stock-reserved orders exist, because older client cancellation does not restore stock.

Active registry administrators can upload Android reel videos through `createReelUpload`. The function issues a five-minute signed PUT for one object, MIME type and byte count. Its runtime identity needs object-write permission on the target bucket and permission to sign blobs. Verify a registry-only upload against staging before rollout.

Legacy order and payment records remain in place. Verify historical payment records against the shop's receipts before relying on them for fulfillment.

The release workflow publishes new signed APKs as versioned GitHub Release assets and updates the website version manifest after upload. Legacy download links redirect to the signed version 47 APK archived at its original commit.

## Cloudflare staging clients

Set the preview-only Vercel variable `VITE_STAGING_ORDER_API` to `https://sk-mobile-shoppy-electronics.patelw401.workers.dev`. Use the **web registration** for `sk-mobile-staging` to set `VITE_STAGING_FIREBASE_API_KEY` and `VITE_STAGING_FIREBASE_APP_ID`. Media and messaging features also use the registration's `VITE_STAGING_FIREBASE_STORAGE_BUCKET` and `VITE_STAGING_FIREBASE_MESSAGING_SENDER_ID`. The staging branch preview rejects missing backend configuration before opening a production Firebase connection.

For a staging Android build, supply the staging Android registration for the app package and set `STAGING_ORDER_API` to the same Worker URL. The app verifies its Firebase project at startup. Both clients read inventory and order history in the staging default Firestore database. Use an email-verified test account with an active staging admin registry entry to test admin cancellation. CI builds with synthetic client registrations and does not perform live sign-in.

The Worker CORS allowlist in `worker/wrangler.toml` selects the protected storefront branch preview. Keep `ENABLE_STAGING_ORDERS=false` until the authenticated Firebase read and backend prerequisites have been verified.
