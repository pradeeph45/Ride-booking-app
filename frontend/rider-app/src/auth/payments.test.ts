import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { clearSession, login } from './api';
import { canPay, getInvoice, getPayment, paymentLine, payNow, type Payment } from './payments';

function json(status: number, body?: unknown): Response {
  return new Response(body === undefined ? null : JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

const base: Payment = {
  bookingId: 't1', amount: 120, currency: 'INR', status: 'SUCCEEDED', attempts: 1,
  reference: 'SIM-1', failureReason: null, createdAt: '2026-01-01T00:00:00Z', updatedAt: '2026-01-01T00:00:00Z',
};

describe('payment client', () => {
  const fetchMock = vi.fn();

  beforeEach(async () => {
    clearSession();
    fetchMock.mockReset();
    vi.stubGlobal('fetch', fetchMock);
    fetchMock.mockResolvedValueOnce(json(200, { accessToken: 'AT', expiresIn: 899 }));
    await login('r@x.com', '123456');
    fetchMock.mockReset();
  });
  afterEach(() => vi.unstubAllGlobals());

  it('treats "no payment yet" (204) as null', async () => {
    fetchMock.mockResolvedValueOnce(new Response(null, { status: 204 }));

    expect(await getPayment('t1')).toBeNull();
    expect(fetchMock.mock.calls[0][0]).toBe('/api/bookings/t1/payment');
  });

  it('treats "no invoice yet" (204) as null', async () => {
    fetchMock.mockResolvedValueOnce(new Response(null, { status: 204 }));

    expect(await getInvoice('t1')).toBeNull();
    expect(fetchMock.mock.calls[0][0]).toBe('/api/bookings/t1/invoice');
  });

  it('pays by POSTing to the retry endpoint', async () => {
    fetchMock.mockResolvedValueOnce(json(200, base));

    const p = await payNow('t1');

    expect(p.status).toBe('SUCCEEDED');
    expect(fetchMock.mock.calls[0][0]).toBe('/api/bookings/t1/payment/retry');
    expect(fetchMock.mock.calls[0][1].method).toBe('POST');
  });
});

describe('payment wording', () => {
  it('says where the payment stands', () => {
    expect(paymentLine(null)).toBe('Payment not started yet');
    expect(paymentLine(base)).toBe('Paid');
    expect(paymentLine({ ...base, status: 'FAILED', failureReason: 'Card declined' })).toBe('Payment failed: Card declined');
    expect(paymentLine({ ...base, status: 'FAILED', failureReason: null })).toBe('Payment failed');
    expect(paymentLine({ ...base, status: 'PENDING' })).toBe('Payment pending');
  });

  it('offers "pay" until the trip is paid', () => {
    expect(canPay(null)).toBe(true);
    expect(canPay({ ...base, status: 'FAILED' })).toBe(true);
    expect(canPay({ ...base, status: 'PENDING' })).toBe(true);
    expect(canPay(base)).toBe(false);
  });
});
