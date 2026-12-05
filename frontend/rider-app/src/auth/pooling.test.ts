import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { clearSession } from './api';
import { createBooking, estimateFares } from './bookings';

const json = (status: number, body?: unknown) =>
  new Response(body === undefined ? null : JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });

const A = { lat: 12.97, lng: 77.6 };
const B = { lat: 12.93, lng: 77.62 };

describe('shared rides and fare confirmation', () => {
  const fetchMock = vi.fn();

  beforeEach(() => {
    clearSession();
    fetchMock.mockReset();
    fetchMock.mockImplementation(async () => json(200, []));
    vi.stubGlobal('fetch', fetchMock);
  });
  afterEach(() => vi.unstubAllGlobals());

  const sent = (call = 0) => JSON.parse(fetchMock.mock.calls[call][1].body);

  it('asks for shared-ride prices only when sharing is chosen', async () => {
    await estimateFares(A, B);
    await estimateFares(A, B, { pool: true });

    expect(sent(0)).not.toHaveProperty('pool');
    expect(sent(1).pool).toBe(true);
  });

  it('sends pool and the fare the rider saw with the booking', async () => {
    await createBooking('CAR_MINI', A, B, 'key-1234', undefined, undefined, { pool: true, expectedFare: 87.5 });

    expect(sent().pool).toBe(true);
    expect(sent().expectedFare).toBe(87.5);
  });

  it('keeps an expected fare of zero rather than dropping it', async () => {
    await createBooking('CAR_MINI', A, B, 'key-1234', undefined, undefined, { expectedFare: 0 });

    expect(sent()).toHaveProperty('expectedFare', 0);
  });

  it('leaves both out of an ordinary booking', async () => {
    await createBooking('CAR_MINI', A, B);

    expect(sent()).not.toHaveProperty('pool');
    expect(sent()).not.toHaveProperty('expectedFare');
  });

  it('surfaces a changed-fare answer so the app can re-show the prices', async () => {
    fetchMock.mockImplementationOnce(async () => json(409, { code: 'FARE_CHANGED' }));

    await expect(createBooking('CAR_MINI', A, B, 'key-1234', undefined, undefined, { expectedFare: 80 }))
      .rejects.toMatchObject({ status: 409, code: 'FARE_CHANGED' });
  });
});
