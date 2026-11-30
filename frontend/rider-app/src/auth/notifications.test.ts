import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { clearSession, login } from './api';
import { badgeText, getInbox, getUnreadCount, markAllRead, markRead, notificationLink } from './notifications';

function json(status: number, body?: unknown): Response {
  return new Response(body === undefined ? null : JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

describe('notification client', () => {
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

  it('loads the inbox with a limit', async () => {
    fetchMock.mockResolvedValueOnce(json(200, { unread: 2, items: [] }));

    const inbox = await getInbox(5);

    expect(inbox.unread).toBe(2);
    expect(fetchMock.mock.calls[0][0]).toBe('/api/notifications?limit=5');
  });

  it('reads just the unread number for the bell', async () => {
    fetchMock.mockResolvedValueOnce(json(200, { unread: 7 }));

    expect(await getUnreadCount()).toBe(7);
    expect(fetchMock.mock.calls[0][0]).toBe('/api/notifications/unread-count');
  });

  it('marks one or all notifications read with POST', async () => {
    fetchMock.mockResolvedValue(new Response(null, { status: 204 }));

    await markRead('n1');
    await markAllRead();

    expect(fetchMock.mock.calls[0][0]).toBe('/api/notifications/n1/read');
    expect(fetchMock.mock.calls[0][1].method).toBe('POST');
    expect(fetchMock.mock.calls[1][0]).toBe('/api/notifications/read-all');
    expect(fetchMock.mock.calls[1][1].method).toBe('POST');
  });
});

describe('notification helpers', () => {
  it('shows no badge for zero, the number up to nine, and 9+ beyond', () => {
    expect(badgeText(0)).toBeNull();
    expect(badgeText(-3)).toBeNull();
    expect(badgeText(1)).toBe('1');
    expect(badgeText(9)).toBe('9');
    expect(badgeText(10)).toBe('9+');
  });

  it('sends drivers to the driver page and riders to their trips', () => {
    expect(notificationLink({ audience: 'DRIVER' })).toBe('/driver');
    expect(notificationLink({ audience: 'RIDER' })).toBe('/trips');
  });
});
