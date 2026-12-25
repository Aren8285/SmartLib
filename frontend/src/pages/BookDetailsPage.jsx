import React, { useCallback, useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ArrowLeft, MapPin } from '../components/icons';
import { getBook, getWaitlistEstimate, requestLoan } from '../api';
import { useToast } from '../context/ToastContext';
import ReadWhileYouWait from '../components/ReadWhileYouWait';
import { coverMark, coverTone } from '../utils/bookDisplay';
import {
  Alert, Badge, Button, Card, EmptyState, PageHeader, Skeleton, StatusBadge,
} from '../components/ui';

function waitPhrase(days) {
  if (days == null) return 'wait time unknown (no usable copies yet)';
  if (days <= 0) return 'expected ready soon';
  return `about ${days} ${days === 1 ? 'day' : 'days'} estimated wait`;
}

export default function BookDetailsPage() {
  const { id } = useParams();
  const toast = useToast();
  const [book, setBook] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [bridgeAvailable, setBridgeAvailable] = useState(false);
  const [estimate, setEstimate] = useState(null);

  const load = useCallback(() => {
    setLoading(true);
    setError('');
    getBook(id).then(setBook).catch((e) => setError(e.message)).finally(() => setLoading(false));
  }, [id]);

  useEffect(() => { load(); }, [load]);

  useEffect(() => {
    if (!book || book.waitlistSize <= 0) {
      setEstimate(null);
      return undefined;
    }
    let cancelled = false;
    getWaitlistEstimate(book.id)
      .then((data) => { if (!cancelled) setEstimate(data); })
      .catch(() => { if (!cancelled) setEstimate(null); });
    return () => { cancelled = true; };
  }, [book]);

  const request = async () => {
    setBusy(true);
    try {
      const res = await requestLoan(book.id);
      toast.success(res.message || 'Request placed.');
      setBridgeAvailable(Boolean(res.bridgeAvailable));
      load();
    } catch (e) {
      toast.error(e.message);
    } finally {
      setBusy(false);
    }
  };

  if (loading) {
    return (
      <div className="page">
        <Link to="/books" className="btn btn--ghost btn--sm"><ArrowLeft size={14} /> Back to catalogue</Link>
        <div className="card"><Skeleton width="40%" height={26} /><Skeleton width="25%" height={12} style={{ marginTop: 10 }} /><Skeleton height={70} style={{ marginTop: 24 }} /></div>
      </div>
    );
  }

  if (error) {
    return (
      <div className="page">
        <Link to="/books" className="btn btn--ghost btn--sm"><ArrowLeft size={14} /> Back to catalogue</Link>
        <Alert tone="error" title="Book not found" action={<Button variant="secondary" onClick={load}>Retry</Button>}>{error}</Alert>
      </div>
    );
  }

  return (
    <div className="page">
      <Link to="/books" className="btn btn--ghost btn--sm" style={{ alignSelf: 'flex-start' }}>
        <ArrowLeft size={14} /> Back to catalogue
      </Link>
      <PageHeader
        eyebrow={book.subject}
        title={book.title}
        subtitle={book.author}
        actions={(
          <>
            {book.shelfCode && (
              <Link to={`/map?shelf=${book.shelfCode}`} className="btn btn--secondary">
                <MapPin size={15} /> Locate on map
              </Link>
            )}
            <Button
              loading={busy}
              onClick={request}
              disabled={Boolean(estimate?.inQueue) && book.availableCopies === 0}
            >
              {estimate?.inQueue && book.availableCopies === 0
                ? `In queue (#${estimate.position})`
                : book.availableCopies > 0 ? 'Request this book' : 'Join the waitlist'}
            </Button>
          </>
        )}
      />

      {bridgeAvailable && (
        <Alert tone="info" title="Free reading while you wait">
          <a href="#read-while-you-wait">See free reading material</a> curated by your library.
        </Alert>
      )}

      <div className="reports-grid">
        <Card>
          <div className="book-detail">
            <span className={`book-cover ${coverTone(book.subject)}`} aria-hidden="true">
              <span className="book-cover__mark">{coverMark(book.title)}</span>
              <span className="book-cover__rule" />
              <span className="book-cover__subject">{book.subject}</span>
            </span>
            <div>
              <StatusBadge status={book.availableCopies > 0 ? 'AVAILABLE' : 'WAITLISTED'} label={book.availableCopies > 0 ? 'On the shelf' : 'All copies out'} />
              <p style={{ color: 'var(--muted)', marginTop: 10, fontSize: '0.86rem' }}>
                {book.availableCopies > 0
                  ? `${book.availableCopies} of ${book.totalCopies} copies are available right now.`
                  : 'Every copy is currently with a reader. Join the queue and you will be notified when one is free.'}
              </p>
              {book.waitlistSize > 0 && (
                <div className="queue-estimate" title={estimate?.basis || ''}>
                  <Badge tone="warning">
                    {book.waitlistSize} {book.waitlistSize === 1 ? 'student' : 'students'} waiting
                  </Badge>
                  {estimate && (
                    <span className="cell-detail">
                      {estimate.inQueue
                        ? `You are #${estimate.position} in the queue · ${estimate.aheadCount} ahead of you · ${waitPhrase(estimate.estimatedWaitDays)}`
                        : `${estimate.aheadCount} in queue ahead of a new request · ${waitPhrase(estimate.estimatedWaitDays)}`}
                    </span>
                  )}
                </div>
              )}
            </div>
          </div>
          <dl className="meta-list">
            <div><dt>ISBN</dt><dd className="mono">{book.isbn || 'Not recorded'}</dd></div>
            <div><dt>Subject</dt><dd>{book.subject}</dd></div>
            <div><dt>Shelf</dt><dd>{book.shelfCode || 'Unassigned'}</dd></div>
            <div><dt>Section</dt><dd>{book.shelfSection || '—'}</dd></div>
            <div><dt>Copies</dt><dd>{book.availableCopies} available / {book.totalCopies} total</dd></div>
            <div>
              <dt>Queue</dt>
              <dd>
                {book.waitlistSize || 0} waiting
                {estimate?.estimatedWaitDays != null
                  ? (estimate.estimatedWaitDays <= 0
                    ? ' · ready soon'
                    : ` · ~${estimate.estimatedWaitDays} ${estimate.estimatedWaitDays === 1 ? 'day' : 'days'} estimated wait`)
                  : ''}
              </dd>
            </div>
          </dl>
        </Card>

        <Card title="Where to find it" subtitle="The library floor is a 4 × 3 grid">
          {book.shelfCode ? (
            <EmptyState
              icon={MapPin}
              title={`Shelf ${book.shelfCode}`}
              description={`${book.shelfSection} · use the library map to see the shelf highlighted on the floor plan.`}
              action={<Link to={`/map?shelf=${book.shelfCode}`} className="btn btn--primary btn--sm">Open library map</Link>}
            />
          ) : (
            <EmptyState icon={MapPin} title="No shelf assigned" description="A librarian has not placed this title on the floor plan yet." />
          )}
        </Card>
      </div>

      {book.availableCopies === 0 && (
        <ReadWhileYouWait bookId={book.id} id="read-while-you-wait" />
      )}
    </div>
  );
}
