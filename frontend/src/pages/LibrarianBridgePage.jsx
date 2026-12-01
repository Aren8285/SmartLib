import React, { useCallback, useEffect, useState } from 'react';
import {
  AlertCircle, ArrowSquareOut, BookOpen, CloudSlash, FileText, LinkSimple, Pencil, Plus,
  ShieldCheck, Trash2,
} from '../components/icons';
import {
  createBridgeResource, deleteBridgeResource, getBooks, getBridgeResources, getBridgeStats,
  getSubjects, suggestBridgeResources, updateBridgeResource,
} from '../api';
import { useToast } from '../context/ToastContext';
import {
  Alert, Badge, Button, Card, ConfirmDialog, EmptyState, Input, Modal, PageHeader,
  Pagination, Select, SkeletonTable, StatCard, Table, Textarea,
} from '../components/ui';

const EMPTY = {
  title: '', description: '', type: 'OPEN_ACCESS', url: '', source: '',
  scope: 'BOOK', bookId: '', subject: '',
};
const SIZE = 10;

const TYPE_META = {
  OPEN_ACCESS: { label: 'Open access', tone: 'success', icon: BookOpen },
  COURSE_NOTES: { label: 'Course notes', tone: 'info', icon: FileText },
  LICENSED: { label: 'Licensed', tone: 'accent', icon: ShieldCheck },
};

function validateForm(form) {
  const title = form.title.trim();
  if (!title) return 'Title is required.';
  if (title.length > 150) return 'Title must be 150 characters or fewer.';
  if (form.description.trim().length > 500) return 'Description must be 500 characters or fewer.';
  if (form.source.trim().length > 120) return 'Source must be 120 characters or fewer.';
  const url = form.url.trim();
  if (!url) return 'URL is required.';
  if (url.length > 500) return 'URL must be 500 characters or fewer.';
  try {
    const parsed = new URL(url);
    if (!['http:', 'https:'].includes(parsed.protocol)) {
      return 'URL must start with http:// or https://.';
    }
  } catch {
    return 'Enter a valid absolute URL.';
  }
  if (form.scope === 'BOOK' && !form.bookId) return 'Choose a book.';
  if (form.scope === 'SUBJECT' && !form.subject) return 'Choose a subject.';
  return '';
}

function TypeBadge({ type }) {
  const meta = TYPE_META[type] || TYPE_META.OPEN_ACCESS;
  const Icon = meta.icon;
  return <Badge tone={meta.tone} icon={Icon}>{meta.label}</Badge>;
}

export default function LibrarianBridgePage() {
  const toast = useToast();
  const [data, setData] = useState({ items: [], totalItems: 0, totalPages: 1 });
  const [stats, setStats] = useState(null);
  const [books, setBooks] = useState([]);
  const [subjects, setSubjects] = useState([]);
  const [filters, setFilters] = useState({ type: '', bookId: '', subject: '', includeInactive: false });
  const [page, setPage] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const [formOpen, setFormOpen] = useState(false);
  const [editing, setEditing] = useState(null);
  const [form, setForm] = useState(EMPTY);
  const [formError, setFormError] = useState('');
  const [saving, setSaving] = useState(false);
  const [suggestions, setSuggestions] = useState([]);
  const [suggestMessage, setSuggestMessage] = useState('');
  const [suggesting, setSuggesting] = useState(false);

  const [deleteTarget, setDeleteTarget] = useState(null);
  const [deleteBusy, setDeleteBusy] = useState(false);

  const load = useCallback(() => {
    setLoading(true);
    setError('');
    Promise.all([
      getBridgeResources({ ...filters, page, size: SIZE }),
      getBridgeStats(),
    ])
      .then(([envelope, nextStats]) => {
        setData(envelope?.items ? envelope : { items: envelope || [], totalItems: 0, totalPages: 1 });
        setStats(nextStats);
      })
      .catch((e) => setError(e.message))
      .finally(() => setLoading(false));
  }, [filters, page]);

  useEffect(() => { load(); }, [load]);

  useEffect(() => {
    getBooks({ size: 100 }).then((envelope) => setBooks(envelope?.items || [])).catch(() => {});
    getSubjects().then(setSubjects).catch(() => {});
  }, []);

  const openAdd = (book) => {
    setEditing(null);
    setForm({
      ...EMPTY,
      scope: 'BOOK',
      bookId: book?.bookId || book?.id || '',
    });
    setFormError('');
    setSuggestions([]);
    setSuggestMessage('');
    setFormOpen(true);
  };

  const openEdit = (resource) => {
    setEditing(resource);
    setForm({
      title: resource.title || '',
      description: resource.description || '',
      type: resource.type || 'OPEN_ACCESS',
      url: resource.url || '',
      source: resource.source || '',
      scope: resource.scope || 'BOOK',
      bookId: resource.bookId || '',
      subject: resource.subject || '',
    });
    setFormError('');
    setSuggestions([]);
    setSuggestMessage('');
    setFormOpen(true);
  };

  const save = async (event) => {
    event.preventDefault();
    const problem = validateForm(form);
    if (problem) {
      setFormError(problem);
      return;
    }
    setSaving(true);
    setFormError('');
    const payload = {
      title: form.title.trim(),
      description: form.description.trim() || null,
      type: form.type,
      url: form.url.trim(),
      source: form.source.trim() || null,
      scope: form.scope,
      bookId: form.scope === 'BOOK' ? form.bookId : null,
      subject: form.scope === 'SUBJECT' ? form.subject : null,
    };
    try {
      if (editing) await updateBridgeResource(editing.id, payload);
      else await createBridgeResource(payload);
      toast.success(editing ? 'SmartBridge resource updated.' : 'SmartBridge resource added.');
      setFormOpen(false);
      load();
    } catch (e) {
      setFormError(e.message);
    } finally {
      setSaving(false);
    }
  };

  const findMatch = async () => {
    if (!form.bookId) {
      setFormError('Choose a book first.');
      return;
    }
    setSuggesting(true);
    setSuggestMessage('');
    setSuggestions([]);
    try {
      const result = await suggestBridgeResources(form.bookId);
      setSuggestions(result.suggestions || []);
      setSuggestMessage(result.message || (result.suggestions?.length
        ? 'Select a match to pre-fill the form.'
        : 'Suggestions are unavailable right now.'));
    } catch (e) {
      setSuggestMessage(e.message || 'Suggestions are unavailable right now.');
    } finally {
      setSuggesting(false);
    }
  };

  const useSuggestion = (suggestion) => {
    setForm((current) => ({
      ...current,
      title: suggestion.title || current.title,
      url: suggestion.url || current.url,
      source: suggestion.source || 'Open Library',
    }));
    setSuggestions([]);
    setSuggestMessage('Match selected. Edit anything you need, then click Save.');
  };

  const doDelete = async () => {
    setDeleteBusy(true);
    try {
      await deleteBridgeResource(deleteTarget.id);
      toast.success('Resource removed from student view.');
      setDeleteTarget(null);
      load();
    } catch (e) {
      toast.error(e.message);
    } finally {
      setDeleteBusy(false);
    }
  };

  const patchFilters = (patch) => {
    setPage(0);
    setFilters((current) => ({ ...current, ...patch }));
  };

  const resources = data.items || [];
  const byType = stats?.byType || {};
  const total = Object.values(byType).reduce((sum, count) => sum + Number(count || 0), 0);
  const curation = stats?.curationTodo || [];
  const mostOpened = stats?.mostOpened || [];

  return (
    <div className="page">
      <PageHeader
        eyebrow="Collection desk"
        title="SmartBridge"
        subtitle="Give waiting students a legal, free reading path while the physical copy is unavailable."
        actions={<Button icon={Plus} onClick={() => openAdd()}>Add resource</Button>}
      />

      <div className="stats-grid">
        <StatCard label="Active resources" value={total} icon={LinkSimple} tone="accent" hint="Visible to students" />
        <StatCard label="Books covered" value={stats?.booksWithResources || 0} icon={BookOpen} hint="With a book-scoped link" />
        <StatCard label="Open access" value={byType.OPEN_ACCESS || 0} icon={BookOpen} tone="success" hint="Free to read" />
        <StatCard label="Course notes" value={byType.COURSE_NOTES || 0} icon={FileText} tone="warning" hint="Lecture material" />
      </div>

      <Card
        title="Curation to-do"
        subtitle="Waitlisted books that still have no free reading path"
        actions={<Badge tone={curation.length ? 'warning' : 'success'}>{curation.length} gap{curation.length === 1 ? '' : 's'}</Badge>}
      >
        {curation.length === 0 ? (
          <EmptyState
            icon={LinkSimple}
            title="Every waitlist has a bridge"
            description="Nice work. Add more resources whenever a new queue appears."
          />
        ) : (
          <ul className="bridge-curation">
            {curation.map((item) => (
              <li key={item.bookId}>
                <span className="bridge-curation__icon" aria-hidden="true"><BookOpen size={17} /></span>
                <div>
                  <strong>{item.title}</strong>
                  <span>{item.subject} · {item.waitlistSize} waiting</span>
                </div>
                <Button size="sm" variant="secondary" onClick={() => openAdd(item)}>Add resource</Button>
              </li>
            ))}
          </ul>
        )}
      </Card>

      <div className="bridge-layout">
        <Card title="Resource library" subtitle="Only active links are shown to students">
          <div className="bridge-filters">
            <Select label="Type" value={filters.type} onChange={(e) => patchFilters({ type: e.target.value })}>
              <option value="">All types</option>
              <option value="OPEN_ACCESS">Open access</option>
              <option value="COURSE_NOTES">Course notes</option>
              <option value="LICENSED">Licensed</option>
            </Select>
            <Select label="Book" value={filters.bookId} onChange={(e) => patchFilters({ bookId: e.target.value })}>
              <option value="">Any book</option>
              {books.map((book) => <option key={book.id} value={book.id}>{book.title}</option>)}
            </Select>
            <Select label="Subject" value={filters.subject} onChange={(e) => patchFilters({ subject: e.target.value })}>
              <option value="">Any subject</option>
              {subjects.map((subject) => <option key={subject} value={subject}>{subject}</option>)}
            </Select>
            <label className="availability-toggle bridge-inactive-toggle">
              <input
                type="checkbox"
                checked={filters.includeInactive}
                onChange={(e) => patchFilters({ includeInactive: e.target.checked })}
              />
              <span><strong>Show inactive</strong><small>Include soft-deleted links</small></span>
            </label>
          </div>

          {error && (
            <Alert tone="error" title="Could not load SmartBridge" action={<Button size="sm" variant="secondary" onClick={load}>Retry</Button>}>
              {error}
            </Alert>
          )}

          {loading ? <SkeletonTable rows={6} columns={5} /> : resources.length === 0 ? (
            <EmptyState
              icon={LinkSimple}
              title="No resources match those filters"
              description="Add a curated link, or clear the filters to see everything."
            />
          ) : (
            <>
              <Table>
                <thead>
                  <tr><th>Resource</th><th>Type</th><th>Scope</th><th>Opens</th><th>Status</th><th><span className="sr-only">Actions</span></th></tr>
                </thead>
                <tbody>
                  {resources.map((resource) => (
                    <tr key={resource.id}>
                      <td>
                        <div className="bridge-title-cell">
                          <strong>{resource.title}</strong>
                          <span>{resource.source || 'Library curated'}</span>
                          <a href={resource.url} target="_blank" rel="noopener noreferrer" className="bridge-url">
                            <ArrowSquareOut size={12} /> {resource.url}
                          </a>
                        </div>
                      </td>
                      <td><TypeBadge type={resource.type} /></td>
                      <td>
                        {resource.scope === 'BOOK'
                          ? <span><Badge tone="neutral">Book</Badge> {resource.bookTitle || 'Unknown book'}</span>
                          : <span><Badge tone="neutral">Subject</Badge> {resource.subject}</span>}
                      </td>
                      <td>{resource.clickCount || 0}</td>
                      <td><Badge tone={resource.active ? 'success' : 'neutral'}>{resource.active ? 'Active' : 'Inactive'}</Badge></td>
                      <td>
                        <div className="row-actions">
                          <Button size="sm" variant="ghost" icon={Pencil} onClick={() => openEdit(resource)}>Edit</Button>
                          {resource.active && (
                            <Button size="sm" variant="ghost" icon={Trash2} onClick={() => setDeleteTarget(resource)}>Soft delete</Button>
                          )}
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </Table>
              <Pagination
                page={data.page || 0}
                totalPages={data.totalPages || 1}
                totalItems={data.totalItems}
                size={data.size || SIZE}
                onChange={setPage}
              />
            </>
          )}
        </Card>

        <Card title="Most opened" subtitle="What students actually use">
          {mostOpened.length === 0 ? (
            <EmptyState title="No opens yet" description="Open counts appear once students use a link." />
          ) : (
            <ol className="bridge-popular">
              {mostOpened.map((resource) => (
                <li key={resource.id}>
                  <span>{resource.title}</span>
                  <strong>{resource.clickCount}</strong>
                </li>
              ))}
            </ol>
          )}
        </Card>
      </div>

      <Modal
        open={formOpen}
        onClose={() => setFormOpen(false)}
        title={editing ? 'Edit SmartBridge resource' : 'Add a SmartBridge resource'}
        description="Store a link to a legal, free source. SmartLib never hosts files for this feature."
        size="lg"
        footer={(
          <>
            <Button variant="ghost" onClick={() => setFormOpen(false)} disabled={saving}>Cancel</Button>
            <Button onClick={save} loading={saving}>{editing ? 'Save changes' : 'Save resource'}</Button>
          </>
        )}
      >
        <form onSubmit={save} noValidate>
          {formError && <Alert tone="error">{formError}</Alert>}
          <div className="field-row">
            <Select
              label="Type"
              value={form.type}
              onChange={(e) => setForm({ ...form, type: e.target.value })}
            >
              <option value="OPEN_ACCESS">Open access</option>
              <option value="COURSE_NOTES">Course notes</option>
              <option value="LICENSED">Licensed</option>
            </Select>
            <Select
              label="Scope"
              value={form.scope}
              onChange={(e) => setForm({
                ...form,
                scope: e.target.value,
                bookId: e.target.value === 'BOOK' ? form.bookId : '',
                subject: e.target.value === 'SUBJECT' ? form.subject : '',
              })}
            >
              <option value="BOOK">A specific book</option>
              <option value="SUBJECT">A whole subject</option>
            </Select>
          </div>

          {form.scope === 'BOOK' ? (
            <div className="bridge-picker-row">
              <Select
                label="Book"
                value={form.bookId}
                onChange={(e) => setForm({ ...form, bookId: e.target.value })}
              >
                <option value="">Choose a book</option>
                {books.map((book) => <option key={book.id} value={book.id}>{book.title} — {book.author}</option>)}
              </Select>
              <Button
                variant="secondary"
                size="sm"
                className="bridge-suggest-button"
                loading={suggesting}
                disabled={!form.bookId}
                onClick={findMatch}
              >
                <CloudSlash size={14} /> Find open-access match
              </Button>
            </div>
          ) : (
            <Select
              label="Subject"
              value={form.subject}
              onChange={(e) => setForm({ ...form, subject: e.target.value })}
            >
              <option value="">Choose a subject</option>
              {subjects.map((subject) => <option key={subject} value={subject}>{subject}</option>)}
            </Select>
          )}

          {suggestMessage && (
            <div className="bridge-suggestions">
              <p className="bridge-suggestions__message">
                {suggestions.length === 0 && <AlertCircle size={14} />}
                {suggestMessage}
              </p>
              {suggestions.map((suggestion) => (
                <button
                  type="button"
                  className="bridge-suggestion"
                  key={suggestion.url}
                  onClick={() => useSuggestion(suggestion)}
                >
                  <span>
                    <strong>{suggestion.title}</strong>
                    <small>{suggestion.author} · {suggestion.confidence === 'HIGH' ? 'ISBN match' : 'Title match'}</small>
                  </span>
                  <Badge tone={suggestion.confidence === 'HIGH' ? 'success' : 'neutral'}>{suggestion.confidence}</Badge>
                </button>
              ))}
            </div>
          )}

          <Input
            label="Title"
            value={form.title}
            maxLength={150}
            onChange={(e) => setForm({ ...form, title: e.target.value })}
          />
          <Input
            label="URL"
            type="url"
            value={form.url}
            maxLength={500}
            placeholder="https://…"
            hint="Only absolute http or https links are accepted."
            onChange={(e) => setForm({ ...form, url: e.target.value })}
          />
          <Input
            label="Source"
            value={form.source}
            maxLength={120}
            placeholder="Open Library, University e-library…"
            onChange={(e) => setForm({ ...form, source: e.target.value })}
          />
          <Textarea
            label="Why this helps (optional)"
            rows={3}
            value={form.description}
            maxLength={500}
            hint="Shown to students under the title."
            onChange={(e) => setForm({ ...form, description: e.target.value })}
          />
          <p className="bridge-note bridge-note--modal">
            Legal note: SmartLib stores links only. Do not upload copyrighted files or link to unauthorised copies.
          </p>
          <button type="submit" hidden />
        </form>
      </Modal>

      <ConfirmDialog
        open={Boolean(deleteTarget)}
        onClose={() => setDeleteTarget(null)}
        onConfirm={doDelete}
        loading={deleteBusy}
        title="Remove this resource?"
        message={deleteTarget ? `“${deleteTarget.title}” will disappear from student view. The record is kept inactive for your audit trail.` : ''}
        confirmLabel="Soft delete"
      />
    </div>
  );
}
