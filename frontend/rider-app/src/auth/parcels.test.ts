import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { clearSession } from './api';
import { createBooking, driverAction, estimateFares, type ParcelInput } from './bookings';

const json = (status: number, body?: unknown) =>
  new Response(body === undefined ? null : JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });

const A = { lat: 12.97, lng: 77.6 };
const B = { lat: 12.93, lng: 77.62 };
const PARCEL: ParcelInput = {
  senderName: 'Asha', senderPhone: '+919800000001', receiverName: 'Ravi', receiverPhone: '+919800000002',
  size: 'SMALL', weightKg: 1.5, description: 'Documents',
};

describe('parcel delivery API calls', () => {
  const fetchMock = vi.fn();

  beforeEach(() => {
    clearSession();
    fetchMock.mockReset();
    vi.stubGlobal('fetch', fetchMock);
  });
  afterEach(() => vi.unstubAllGlobals());

  it('asks for parcel prices only when a size is given', async () => {
    fetchMock.mockImplementation(async () => json(200, []));

    await estimateFares(A, B);
    await estimateFares(A, B, { parcelSize: 'LARGE' });

    expect(JSON.parse(fetchMock.mock.calls[0][1].body)).not.toHaveProperty('parcelSize');
    expect(JSON.parse(fetchMock.mock.calls[1][1].body).parcelSize).toBe('LARGE');
  });

  it('sends the parcel with the booking, and never a price or a delivery code', async () => {
    fetchMock.mockResolvedValueOnce(json(201, { id: 'b1' }));

    await createBooking('AUTO', A, B, 'key-1234', undefined, PARCEL);

    const sent = JSON.parse(fetchMock.mock.calls[0][1].body);
    expect(sent.parcel).toEqual(PARCEL);
    expect(sent.parcel).not.toHaveProperty('deliveryCode'); // the server makes the code
    expect(sent).not.toHaveProperty('fare');
  });

  it('leaves parcel and schedule out of an ordinary ride request', async () => {
    fetchMock.mockResolvedValueOnce(json(201, { id: 'b1' }));

    await createBooking('BIKE', A, B);

    const sent = JSON.parse(fetchMock.mock.calls[0][1].body);
    expect(sent).not.toHaveProperty('parcel');
    expect(sent).not.toHaveProperty('scheduledFor');
  });

  it('sends the delivery code when completing, and no body for other steps', async () => {
    fetchMock.mockImplementation(async () => json(200, { id: 'b1' }));

    await driverAction('b1', 'complete', '4821');
    await driverAction('b1', 'start');

    expect(fetchMock.mock.calls[0][0]).toBe('/api/bookings/b1/complete');
    expect(JSON.parse(fetchMock.mock.calls[0][1].body)).toEqual({ deliveryCode: '4821' });
    expect(fetchMock.mock.calls[1][1].body).toBeUndefined();
  });

  it('surfaces a wrong-code answer so the driver app can show it', async () => {
    fetchMock.mockResolvedValueOnce(json(422, { code: 'WRONG_DELIVERY_CODE' }));

    await expect(driverAction('b1', 'complete', '0000')).rejects.toMatchObject({ status: 422, code: 'WRONG_DELIVERY_CODE' });
  });
});
