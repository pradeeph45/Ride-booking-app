import { api } from './api';

export interface AppNotification {
  id: string;
  audience: 'RIDER' | 'DRIVER';
  type: string;
  title: string;
  body: string;
  bookingId: string | null;
  createdAt: string;
  read: boolean;
}

export interface Inbox {
  unread: number;
  items: AppNotification[];
}

export const getInbox = (limit = 20) => api<Inbox>(`/api/notifications?limit=${limit}`);

/** Just the number for the bell: cheap enough to poll. */
export async function getUnreadCount(): Promise<number> {
  return (await api<{ unread: number }>('/api/notifications/unread-count')).unread;
}

/** Marking an already-read notification is harmless. */
export const markRead = (id: string) => api<void>(`/api/notifications/${id}/read`, { method: 'POST' });

export const markAllRead = () => api<void>('/api/notifications/read-all', { method: 'POST' });

/** Where a notification leads: drivers to the driver page, riders to their trips. */
export const notificationLink = (n: Pick<AppNotification, 'audience'>): string => (n.audience === 'DRIVER' ? '/driver' : '/trips');

/** What the bell badge says: nothing for zero, "9+" for many. */
export function badgeText(unread: number): string | null {
  if (unread <= 0) return null;
  return unread > 9 ? '9+' : String(unread);
}
