import React, { useCallback, useEffect, useState } from 'react';
import { ListOrdered, SlidersHorizontal, X } from '../components/icons';
import { getBooks, getSubjects, getWaitlistForBook } from '../api';
import { formatDateTime } from '../utils/format';
import {
  Alert, Button, EmptyState, Input, PageHeader, Select, SkeletonTable, StatusBadge, Table,
} from '../components/ui';

const EMPTY_BOOK_FILTERS = { query: '', subject: '', queuedOnly: false };
const EMPTY_QUEUE_FILTERS = { q: '', status: 'WAITING', from: '', to: '' };
const STATUS_OPTIONS = [
  { value: 'WAITING', label: 'Waiting only' },
  { value: 'FULFILLED', label: 'Fulfilled' },
  { value: 'REMOVED', label: 'Removed / cancelled' },
  { value: 'ALL', label: 'All statuses' },
];

export default function WaitlistsPage() {
  const [books, setBooks] = useState([]);
  const [subjects, setSubjects] = useState([]);
  const [booksLoading, setBooksLoading] = useState(true);
  const [bookFilters, setBookFilters] = useState(EMPTY_BOOK_FILTERS);
  const [selected, setSelected] = useState('');
  const [queue, setQueue] = useState([]);
  const [queueFilters, setQueueFilters] = useState(EMPTY_QUEUE_FILTERS);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [filtersOpen, setFiltersOpen] = useState(true);

  useEffect(() => {
    getSubjects().then((rows) => setSubjects(rows || [])).catch(() => {});
  }, []);

  // Book picker search: server-side query + subject filter, debounced.
  useEffect(() => {
    let cancelled = false;
    const timer = setTimeout(() => {
      setBooksLoading(true);
      getBooks({ query: bookFilters.query.trim(), subject: bookFilters.subject, size: 100, sort: 'title' })
        .then((envelope) => {
          if (!cancelled) setBooks(envelope?.items || envelope || []);
        })
        .catch((e) => {
          if (!cancelled) setError(e.message);
        })
        .finally(() => {
          if (!cancelled) setBooksLoading(false);
        });
    }, 220);
    return () => { cancelled = true; clearTimeout(timer); };
  }, [bookFilters.query, bookFilters.subject]);

  const visibleBooks = bookFilters.queuedOnly
    ? books.filter((book) => book.waitlistSize > 0)
    : books;

  const pick = useCallback((bookId) => {
    setSelected(bookId);
    setQueue([]);
    setQueueFilters(EMPTY_QUEUE_FILTERS);
    setError('');
  }, []);

  useEffect(() => {
    if (!selected) {
      setQueue([]);
      return undefined;
    }
    let cancelled = false;
    const timer = setTimeout(async () => {
      setLoading(true);
      setError('');
      try {
        const data = await getWaitlistForBook(selected, {
          q: queueFilters.q.trim(),
          status: queueFilters.status,
          from: queueFilters.from ? new Date(`${queueFilters.from}T00:00:00`).toISOString() : '',
          to: queueFilters.to ? new Date(`${queueFilters.to}T23:59:59.999`).toISOString() : '',
        });
        if (!cancelled) setQueue(data || []);
      } catch (e) {
        if (!cancelled) setError(e.message);
      } finally {
        if (!cancelled) setLoading(false);
      }
    }, 220);
    return () => { cancelled = true; clearTimeout(timer); };
  }, [selected, queueFilters]);

  const chosen = books.find((b) => b.id === selected);
  const updateBookFilter = (patch) => setBookFilters((current) => ({ ...current, ...patch }));
  const updateQueueFilter = (patch) => setQueueFilters((current) => ({ ...current, ...patch }));

  const queueChips = [
    queueFilters.q.trim() && { key: 'q', label: `Name: ${queueFilters.q.trim()}`, clear: () => updateQueueFilter({ q: '' }) },
    queueFilters.status !== 'WAITING' && {
      key: 'status',
      label: STATUS_OPTIONS.find((s) => s.value === queueFilters.status)?.label,
      clear: () => updateQueueFilter({ status: 'WAITING' }),
    },
    queueFilters.from && { key: 'from', label: `From ${queueFilters.from}`, clear: () => updateQueueFilter({ from: '' }) },
    queueFilters.to && { key: 'to', label: `To ${queueFilters.to}`, clear: () => updateQueueFilter({ to: '' }) },
  ].filter(Boolean);
  const bookChips = [
    bookFilters.query.trim() && { key: 'query', label: `Title: ${bookFilters.query.trim()}`, clear: () => updateBookFilter({ query: '' }) },
    bookFilters.subject && { key: 'subject', label: `Subject: ${bookFilters.subject}`, clear: () => updateBookFilter({ subject: '' }) },
    bookFilters.queuedOnly && { key: 'queuedOnly', label: 'Queued only', clear: () => updateBookFilter({ queuedOnly: false }) },
  ].filter(Boolean);
  const filterCount = queueChips.length + bookChips.length;

  return (
    <div className="page">
      <PageHeader
        eyebrow="Librarian"
        title="Waitlists"
        subtitle="Inspect FIFO queues, filter books and students, and see who is waiting."
        actions={(
          <Button
            variant="secondary"
            icon={SlidersHorizontal}
            onClick={() => setFiltersOpen((open) => !open)}
            aria-expanded={filtersOpen}
          >
            Filters{filterCount > 0 ? ` (${filterCount})` : ''}
          </Button>
        )}
      />

      {error && <Alert tone="error" title="Could not load the waitlist">{error}</Alert>}

      {filtersOpen && (
        <section className="card waitlist-filters" aria-label="Waitlist filters">
          <div className="waitlist-filters__row">
            <Input
              label="Find a book"
              placeholder="Title, author or ISBN…"
              value={bookFilters.query}
              onChange={(e) => updateBookFilter({ query: e.target.value })}
              className="waitlist-filters__search"
            />
            <Select
              label="Subject"
              value={bookFilters.subject}
              onChange={(e) => updateBookFilter({ subject: e.target.value })}
            >
              <option value="">All subjects</option>
              {subjects.map((subject) => <option key={subject} value={subject}>{subject}</option>)}
            </Select>
            <label className="availability-toggle">
              <input
                type="checkbox"
                checked={bookFilters.queuedOnly}
                onChange={(e) => updateBookFilter({ queuedOnly: e.target.checked })}
              />
              <span><strong>Queued only</strong><small>Hide books with no waiting students</small></span>
            </label>
          </div>

          <div className="waitlist-filters__row">
            <Select
              label="Book"
              value={selected}
              onChange={(e) => pick(e.target.value)}
              style={{ minWidth: 280 }}
            >
              <option value="">
                {booksLoading ? 'Loading books…' : `Select a book (${visibleBooks.length})`}
              </option>
              {visibleBooks.map((book) => (
                <option key={book.id} value={book.id}>
                  {book.title} — {book.waitlistSize > 0 ? `${book.waitlistSize} waiting` : 'no queue'}
                </option>
              ))}
            </Select>
            {chosen && (
              <span className="badge badge--info">
                {chosen.availableCopies} available · {chosen.totalCopies} copies · {chosen.waitlistSize} waiting
              </span>
            )}
            {(bookChips.length > 0 || chosen) && (
              <Button variant="ghost" size="sm" onClick={() => { setBookFilters(EMPTY_BOOK_FILTERS); pick(''); }}>
                Clear book filters
              </Button>
            )}
          </div>

          {selected && (
            <div className="waitlist-filters__row waitlist-filters__row--queue">
              <Input
                label="Filter students in this queue"
                placeholder="Student name…"
                value={queueFilters.q}
                onChange={(e) => updateQueueFilter({ q: e.target.value })}
                className="waitlist-filters__student"
              />
              <Select
                label="Queue status"
                value={queueFilters.status}
                onChange={(e) => updateQueueFilter({ status: e.target.value })}
              >
                {STATUS_OPTIONS.map((option) => (
                  <option key={option.value} value={option.value}>{option.label}</option>
                ))}
              </Select>
              <Input
                label="Joined from"
                type="date"
                value={queueFilters.from}
                onChange={(e) => updateQueueFilter({ from: e.target.value })}
              />
              <Input
                label="Joined to"
                type="date"
                value={queueFilters.to}
                onChange={(e) => updateQueueFilter({ to: e.target.value })}
              />
              {queueChips.length > 0 && (
                <Button
                  variant="ghost"
                  size="sm"
                  icon={X}
                  onClick={() => setQueueFilters(EMPTY_QUEUE_FILTERS)}
                >
                  Clear queue filters
                </Button>
              )}
            </div>
          )}

          {filterCount > 0 && (
            <div className="active-filters" aria-label="Active waitlist filters">
              {[...bookChips, ...queueChips].map((chip) => (
                <button
                  type="button"
                  className="active-filter"
                  key={chip.key}
                  onClick={chip.clear}
                  aria-label={`Remove filter: ${chip.label}`}
                  title={`Remove filter: ${chip.label}`}
                >
                  {chip.label}
                  <X size={12} aria-hidden="true" />
                </button>
              ))}
            </div>
          )}
        </section>
      )}

      {loading ? <SkeletonTable rows={4} columns={4} /> : !selected ? (
        <EmptyState
          icon={ListOrdered}
          title="Choose a book"
          description="Pick a book above, then filter its queue by student name, status or join date."
        />
      ) : queue.length === 0 ? (
        <EmptyState
          icon={ListOrdered}
          title={queueChips.length > 0 ? 'No students match these filters' : 'No one is waiting'}
          description={queueChips.length > 0
            ? 'Try a different name, status or date range, or clear the queue filters.'
            : `“${chosen?.title || 'This book'}” has no waiting students.`}
        />
      ) : (
        <>
          <div className="row" style={{ justifyContent: 'space-between' }}>
            <span className="cell-detail" role="status">
              Showing <strong>{queue.length}</strong> queue {queue.length === 1 ? 'entry' : 'entries'}
              {queueChips.length > 0 ? ' matching your filters' : ''}
              {selected ? ` · positions stay based on the full FIFO waiting queue` : ''}
            </span>
          </div>
          <Table>
            <thead><tr><th>Position</th><th>Student</th><th>Status</th><th>Joined</th></tr></thead>
            <tbody>
              {queue.map((entry, index) => (
                <tr key={entry.entryId || entry.id || index}>
                  <td><strong>{entry.position > 0 ? `#${entry.position}` : '—'}</strong></td>
                  <td>{entry.studentName}</td>
                  <td><StatusBadge status={entry.status} /></td>
                  <td>{formatDateTime(entry.joinedAt)}</td>
                </tr>
              ))}
            </tbody>
          </Table>
        </>
      )}

      <Alert tone="info" title="How promotion works">
        When a copy is returned or added, the oldest WAITING entry is atomically promoted to READY_FOR_PICKUP.
        If the student does not collect it within 48 hours, it moves to the next person.
      </Alert>
    </div>
  );
}
