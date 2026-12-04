# Stripe: testing and webhooks

Stripe is off by default (`ridebooking.payments.provider: simulated`). Never put a key in a file or commit one:
keys come from environment variables only.

## 1. Try it against real Stripe (test mode, no real money)

1. In the Stripe dashboard, switch to **Test mode** and copy a secret key (`sk_test_...`).
2. In your own shell (the key stays in that shell only):

   ```powershell
   $env:STRIPE_SECRET_KEY = "sk_test_..."
   mvn -o test -Dtest=StripeLiveSmokeTest -pl services/booking-service
   ```

   The test is skipped unless the key starts with `sk_test_`, so a live key can never trigger it. It checks:
   saving a card, charging it, a partial refund, the same idempotency key twice giving one charge/refund, a card
   that is declined when charged, and that one rider cannot claim another rider's card setup.
3. It uses USD. This app charges INR: before going live, confirm your Stripe account can take INR off-session
   (saved-card) payments, which in India may need extra setup such as mandates. That is a Stripe account question,
   not something the tests can settle.
4. Test objects (customers, payments) appear in your Stripe test dashboard. They are safe to delete.

## 2. Run the service on Stripe

```powershell
$env:STRIPE_SECRET_KEY    = "sk_test_..."
$env:STRIPE_WEBHOOK_SECRET = "whsec_..."     # see below
# plus the usual BOOKING_DB_PASSWORD, BOOKING_CLIENT_SECRET, ...
# set ridebooking.payments.provider=stripe (application.yml, or the env var RIDEBOOKING_PAYMENTS_PROVIDER=stripe)
```

Startup fails with a clear message if `provider=stripe` and the key is missing.

## 3. Webhooks

Stripe tells us the result of a payment or refund even when our own request never got an answer.

- Endpoint: `POST /webhooks/stripe` (no login: the signature is the credential; bad signature gives 400).
- Local testing with the Stripe CLI:

  ```
  stripe listen --forward-to localhost:8082/webhooks/stripe
  ```

  It prints a `whsec_...` signing secret: use it as `STRIPE_WEBHOOK_SECRET`.
- In the dashboard (Developers, Webhooks), point an endpoint at `https://<your-host>/webhooks/stripe` and
  subscribe to these events (check the exact names in the dashboard's event list, Stripe renames them over time):
  - `payment_intent.succeeded`, `payment_intent.payment_failed`
  - `refund.updated`, `refund.failed`, `charge.refund.updated`
- The service handles repeats, replays and out-of-order events safely, so Stripe retrying is harmless.

## Known limits

- A card that needs extra verification (3-D Secure) when charged automatically is treated as a decline; the rider
  pays from the app instead. A proper "ask the rider to verify" flow is not built yet.
- Removing a saved card only forgets it on our side; it is not detached at Stripe.
- Stripe forgets idempotency keys after about 24 hours, so automatic retries stop after 20 hours
  (`ridebooking.payments.reconcile.max-age`); older stuck items are logged for a person to check in the dashboard.
