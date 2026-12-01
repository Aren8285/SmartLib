import React, { useCallback, useEffect, useState } from 'react';
import { BookOpen, CheckCircle2, FileText, LinkSimple, ShieldCheck } from './icons';
import { getBridgeForBook, markBridgeRead, openBridgeResource, requestLoan } from '../api';
import { useToast } from '../context/ToastContext';
import {
  Alert, Badge, Button, Card, EmptyState, Skeleton,
} from './ui';

const TYPE_META = {
  OPEN_ACCESS: { label: 'Open access', tone: 'success', icon: BookOpen },
  COURSE_NOTES: { label: 'Course notes', tone: 'info', icon: FileText },
  LICENSED: { label: 'Licensed', tone: 'accent', icon: ShieldCheck },
};

export default function ReadWhileYouWait({ bookId, id }) {
  const toast = useToast();
  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState('');

  const load = useCallback(() => {
    if (!bookId) return;
    setLoading(true);
    setError('');
    getBridgeForBook(bookId)
      .then(setData)
      .catch((e) => setError(e.message))
      .finally(() => setLoading(false));
  }, [bookId]);

  useEffect(() => { load(); }, [load]);

  const open = async (item) => {
    setBusy(`open-${item.id}`);
    try {
      const res = await openBridgeResource(item.resourceId || item.id);
      window.open(res.url, '_blank', 'noopener,noreferrer');
    } catch (e) {
      toast.error(e.message);
    } finally {
      setBusy('');
    }
  };

  const markRead = async (item) => {
    setBusy(`read-${item.id}`);
    try {
      const res = await markBridgeRead(item.resourceId || item.id);
      setData((current) => ({
        ...current,
        items: current.items.map((entry) => entry.id === item.id
          ? { ...entry, alreadyRead: true }
          : entry),
      }));
      toast.success(res.message || `Marked as read. +${res.pointsAwarded} points.`);
    } catch (e) {
      toast.error(e.message);
    } finally {
      setBusy('');
    }
  };

  const requestAlternative = async (item) => {
    setBusy(`request-${item.id}`);
    try {
      const res = await requestLoan(item.bookId);
      toast.success(res.message || 'Request placed.');
      load();
    } catch (e) {
      toast.error(e.message);
    } finally {
      setBusy('');
    }
  };

  const items = data?.items || [];

  return (
    <Card
      id={id}
      className="bridge-panel"
      title="Read while you wait"
      subtitle="A librarian-curated bridge to free, legal reading."
      actions={<Badge tone="accent" icon={LinkSimple}>SmartBridge</Badge>}
    >
      {loading ? (
        <div className="bridge-skeleton" aria-label="Loading free reading material" role="status">
          <Skeleton height={46} />
          <Skeleton height={46} />
          <Skeleton height={46} />
        </div>
      ) : error ? (
        <Alert
          tone="error"
          title="Could not load free reading material"
          action={<Button size="sm" variant="secondary" onClick={load}>Retry</Button>}
        >
          {error}
        </Alert>
      ) : items.length === 0 ? (
        <EmptyState
          icon={LinkSimple}
          title="No free material for this book yet"
          description="Your librarians are still curating links for this title. Check back soon."
        />
      ) : (
        <ul className="bridge-list">
          {items.map((item) => {
            if (item.kind === 'AVAILABLE_BOOK') {
              return (
                <li className="bridge-item bridge-item--book" key={`book-${item.id}`}>
                  <span className="bridge-item__icon" aria-hidden="true"><BookOpen size={19} /></span>
                  <div className="bridge-item__body">
                    <div className="bridge-item__title-row">
                      <strong>{item.title}</strong>
                      <Badge tone="success">Available now</Badge>
                    </div>
                    <p>{item.subject || 'Same subject'} · {item.availableCopies} cop{item.availableCopies === 1 ? 'y' : 'ies'} free</p>
                  </div>
                  <div className="bridge-item__actions">
                    <Button
                      size="sm"
                      variant="secondary"
                      loading={busy === `request-${item.id}`}
                      onClick={() => requestAlternative(item)}
                    >
                      Request this instead
                    </Button>
                  </div>
                </li>
              );
            }
            const meta = TYPE_META[item.type] || TYPE_META.OPEN_ACCESS;
            const Icon = meta.icon;
            return (
              <li className="bridge-item" key={`resource-${item.id}`}>
                <span className="bridge-item__icon" aria-hidden="true"><Icon size={19} /></span>
                <div className="bridge-item__body">
                  <div className="bridge-item__title-row">
                    <strong>{item.title}</strong>
                    <Badge tone={meta.tone}>{meta.label}</Badge>
                  </div>
                  <p>
                    {item.source || 'Library curated'}
                    {item.scope === 'SUBJECT' && item.subject ? ` · ${item.subject}` : ''}
                  </p>
                  {item.description && <p className="bridge-item__description">{item.description}</p>}
                </div>
                <div className="bridge-item__actions">
                  <Button
                    size="sm"
                    variant="secondary"
                    icon={LinkSimple}
                    loading={busy === `open-${item.id}`}
                    onClick={() => open(item)}
                  >
                    Open
                  </Button>
                  <Button
                    size="sm"
                    variant={item.alreadyRead ? 'ghost' : 'primary'}
                    icon={item.alreadyRead ? CheckCircle2 : undefined}
                    disabled={item.alreadyRead}
                    loading={busy === `read-${item.id}`}
                    onClick={() => markRead(item)}
                  >
                    {item.alreadyRead ? 'Read' : 'Mark as read (+2 pts)'}
                  </Button>
                </div>
              </li>
            );
          })}
        </ul>
      )}
      <p className="bridge-note">
        Free and legal resources curated by your library. Links open external sites.
      </p>
    </Card>
  );
}
