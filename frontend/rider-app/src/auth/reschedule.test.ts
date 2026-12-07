import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { clearSession } from './api';
import { rescheduleBooking } from './bookings';
import { toLocalInput } from '../ui/format';

const json = (status: number, body?: unknown) =>
  new Response(body === undefined ? null : JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });

describe('rescheduling a scheduled ride', () => {
  const fetchMock = vi.fn();

  beforeEach(() => {
    clearSession();
    fetchMock.mockReset();
    vi.stubGlobal('fetch', fetchMock);
  });
  afterEach(() => vi.unstubAllGlobals());

  it('posts only the new pickup time to the ride', async () => {
    fetchMock.mockImplementation(async () => json(200, { id: 'b1', status: 'REQUESTED' }));

    await rescheduleBooking('b1', '2026-07-01T09:30:00.000Z');

    expect(fetchMock.mock.calls[0][0]).toBe('/api/bookings/b1/reschedule');
    expect(fetchMock.mock.calls[0][1].method).toBe('POST');
    expect(JSON.parse(fetchMock.mock.calls[0][1].body)).toEqual({ scheduledFor: '2026-07-01T09:30:00.000Z' });
  });

  it('surfaces "a driver already has it" so the page can explain', async () => {
    fetchMock.mockImplementation(async () => json(409, { code: 'RESCHEDULE_NOT_ALLOWED' }));

    await expect(rescheduleBooking('b1', '2026-07-01T09:30:00.000Z'))
      .rejects.toMatchObject({ status: 409, code: 'RESCHEDULE_NOT_ALLOWED' });
  });

  it('turns a date into the value a datetime-local input expects, in the rider\'s own time zone', () => {
    const d = new Date(2026, 6, 1, 9, 30, 45); // local time: 1 July 2026, 09:30:45

    expect(toLocalInput(d)).toBe('2026-07-01T09:30');
    expect(new Date(toLocalInput(d)).getTime()).toBe(new Date(2026, 6, 1, 9, 30).getTime()); // reads back as the same local minute
  });
});
