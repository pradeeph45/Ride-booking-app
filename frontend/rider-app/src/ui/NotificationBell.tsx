import { useCallback, useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  badgeText, getInbox, getUnreadCount, markAllRead, markRead, notificationLink, type AppNotification,
} from '../auth/notifications';
import { timeAgo } from './format';

const POLL_MS = 15_000;

/**
 * The bell in the header: a badge with the unread count (refreshed every 15 s while the tab is visible) and a
 * dropdown with the latest messages. Opening a message marks it read and takes you to the right page.
 */
export default function NotificationBell() {
  const [unread, setUnread] = useState(0);
  const [open, setOpen] = useState(false);
  const [items, setItems] = useState<AppNotification[] | null>(null);
  const [failed, setFailed] = useState(false);
  const box = useRef<HTMLDivElement>(null);
  const navigate = useNavigate();

  const refreshCount = useCallback(() => {
    getUnreadCount().then(setUnread).catch(() => undefined); // a failed poll just keeps the old number
  }, []);

  useEffect(() => {
    refreshCount();
    const timer = setInterval(() => { if (!document.hidden) refreshCount(); }, POLL_MS);
    return () => clearInterval(timer);
  }, [refreshCount]);

  const load = useCallback(async () => {
    try {
      const inbox = await getInbox(20);
      setItems(inbox.items);
      setUnread(inbox.unread);
      setFailed(false);
    } catch {
      setFailed(true);
    }
  }, []);

  useEffect(() => {
    if (!open) return;
    void load();
    const close = (e: MouseEvent | KeyboardEvent) => {
      if (e instanceof KeyboardEvent ? e.key === 'Escape' : !box.current?.contains(e.target as Node)) setOpen(false);
    };
    document.addEventListener('mousedown', close);
    document.addEventListener('keydown', close);
    return () => {
      document.removeEventListener('mousedown', close);
      document.removeEventListener('keydown', close);
    };
  }, [open, load]);

  async function openItem(n: AppNotification) {
    setOpen(false);
    if (!n.read) {
      setUnread((u) => Math.max(0, u - 1));
      markRead(n.id).catch(() => refreshCount());
    }
    navigate(notificationLink(n));
  }

  async function readAll() {
    setItems((list) => list && list.map((n) => ({ ...n, read: true })));
    setUnread(0);
    markAllRead().catch(() => refreshCount());
  }

  const badge = badgeText(unread);
  return (
    <div className="bell" ref={box}>
      <button className="btn ghost sm bell-btn" aria-label={badge ? `Notifications, ${unread} unread` : 'Notifications'}
        aria-expanded={open} aria-haspopup="true" onClick={() => setOpen(!open)}>
        <span aria-hidden="true">🔔</span>
        {badge && <span className="bell-badge" aria-hidden="true">{badge}</span>}
      </button>

      {open && (
        <div className="bell-panel card" role="dialog" aria-label="Notifications">
          <div className="bell-head">
            <strong>Notifications</strong>
            {unread > 0 && <button className="btn ghost sm" onClick={readAll}>Mark all read</button>}
          </div>
          {failed && <div role="alert" className="alert error">Could not load notifications.</div>}
          {!failed && items === null && <div className="skeleton" style={{ height: 60 }} />}
          {!failed && items !== null && items.length === 0 && <p className="hint">Nothing yet. Updates about your rides will appear here.</p>}
          <ul className="bell-list">
            {items?.map((n) => (
              <li key={n.id}>
                <button className={`bell-item${n.read ? '' : ' unread'}`} onClick={() => openItem(n)}>
                  <span className="bell-title">{n.title}</span>
                  <span className="bell-body">{n.body}</span>
                  <span className="hint">{timeAgo(n.createdAt)}</span>
                </button>
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}
