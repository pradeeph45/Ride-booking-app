import { useCallback, useEffect, useState } from 'react';
import { formatMoney } from '../auth/bookings';
import { canPay, getInvoice, getPayment, paymentLine, payNow, type Invoice, type Payment } from '../auth/payments';

/**
 * Payment status for a completed trip, with the invoice once paid. If the automatic charge did not go through the
 * rider can try again; the server never charges a paid trip twice, so tapping twice is harmless.
 */
export default function PaymentPanel({ bookingId }: { bookingId: string }) {
  const [payment, setPayment] = useState<Payment | null | undefined>(undefined); // undefined = loading
  const [invoice, setInvoice] = useState<Invoice | null>(null);
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    const p = await getPayment(bookingId).catch(() => null);
    setPayment(p);
    setInvoice(p?.status === 'SUCCEEDED' ? await getInvoice(bookingId).catch(() => null) : null);
  }, [bookingId]);

  useEffect(() => { void load(); }, [load]);

  async function pay() {
    if (busy) return;
    setBusy(true);
    setError(null);
    try {
      await payNow(bookingId);
      await load();
    } catch {
      setError('We could not reach the payment service. Please try again.');
    } finally {
      setBusy(false);
    }
  }

  if (payment === undefined) return null;

  const paid = payment?.status === 'SUCCEEDED';
  return (
    <div className={`payment ${paid ? 'paid' : 'due'}`} aria-label="Payment">
      <div className="payment-head">
        <span aria-hidden="true">{paid ? '✅' : '💳'}</span>
        <strong>{paymentLine(payment)}</strong>
        {payment && <span className="grow price">{formatMoney(payment.amount, payment.currency)}</span>}
      </div>

      {canPay(payment) && (
        <button className="btn sm" onClick={pay} disabled={busy}>
          {busy ? 'Paying…' : payment ? 'Try payment again' : 'Pay now'}
        </button>
      )}
      {error && <div role="alert" className="alert error">{error}</div>}

      {invoice && (
        <>
          <button className="btn secondary sm" onClick={() => setOpen(!open)} aria-expanded={open}>
            {open ? 'Hide invoice' : `View invoice ${invoice.invoiceNumber}`}
          </button>
          {open && (
            <dl className="invoice" aria-label="Invoice">
              <dt>Invoice</dt><dd>{invoice.invoiceNumber}</dd>
              <dt>Date</dt><dd>{new Date(invoice.issuedAt).toLocaleString()}</dd>
              <dt>Trip</dt><dd>{invoice.distanceKm.toFixed(1)} km · {invoice.minutes} min{invoice.fareSource === 'METERED' ? ' (metered)' : ' (as quoted)'}</dd>
              <dt>Subtotal</dt><dd>{formatMoney(invoice.subtotal, invoice.currency)}</dd>
              <dt>Tax ({(invoice.taxRate * 100).toFixed(0)}%)</dt><dd>{formatMoney(invoice.taxAmount, invoice.currency)}</dd>
              <dt>Total paid</dt><dd><strong>{formatMoney(invoice.total, invoice.currency)}</strong></dd>
            </dl>
          )}
        </>
      )}
    </div>
  );
}
