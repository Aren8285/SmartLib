import React, { useCallback, useEffect, useState } from 'react';
import {
  AlertTriangle, CheckCircle2, Clock3, Info, RefreshCw, ShieldCheck,
} from '../components/icons';
import { getSystemHealth } from '../api';
import { formatDateTime } from '../utils/format';
import {
  Alert, Badge, Button, Card, EmptyState, PageHeader, Skeleton, StatCard, Table,
} from '../components/ui';

function formatUptime(seconds = 0) {
  const s = Math.max(0, Math.floor(seconds));
  const days = Math.floor(s / 86400);
  const hours = Math.floor((s % 86400) / 3600);
  const mins = Math.floor((s % 3600) / 60);
  if (days > 0) return `${days}d ${hours}h`;
  if (hours > 0) return `${hours}h ${mins}m`;
  return `${mins}m`;
}

function formatValue(value) {
  if (typeof value === 'boolean') return value ? 'Yes' : 'No';
  if (value === null || value === undefined) return '—';
  return String(value);
}

function toneForStatus(status) {
  if (status === 'UP' || status === 'OK') return 'success';
  if (status === 'DEGRADED' || status === 'ATTENTION') return 'warning';
  return 'danger';
}

export default function SystemHealthPage() {
  const [health, setHealth] = useState(null);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState('');

  const load = useCallback((quiet = false) => {
    if (quiet) setRefreshing(true);
    else setLoading(true);
    setError('');
    getSystemHealth()
      .then(setHealth)
      .catch((e) => setError(e.message))
      .finally(() => {
        setLoading(false);
        setRefreshing(false);
      });
  }, []);

  useEffect(() => { load(); }, [load]);

  if (loading) {
    return (
      <div className="page">
        <PageHeader eyebrow="Librarian" title="System health" />
        <div className="stats-grid">
          {Array.from({ length: 4 }).map((_, i) => (
            <div className="stat-card" key={i}><Skeleton width="50%" height={10} /><Skeleton width="35%" height={26} style={{ marginTop: 12 }} /></div>
          ))}
        </div>
        <div className="card"><Skeleton height={180} /></div>
      </div>
    );
  }

  if (error && !health) {
    return (
      <div className="page">
        <PageHeader eyebrow="Librarian" title="System health" />
        <Alert tone="error" title="Could not run the health check" action={<Button variant="secondary" size="sm" onClick={() => load()}>Retry</Button>}>
          {error}
        </Alert>
      </div>
    );
  }

  const statusTone = toneForStatus(health.status);
  const db = health.database || {};
  const memory = health.memory || {};
  const invariants = health.invariants || {};
  const configEntries = Object.entries(health.configuration || {});

  return (
    <div className="page">
      <PageHeader
        eyebrow="Librarian"
        title="System health"
        subtitle="What the library runs on, how it is maintained, and the checks that keep it consistent."
        actions={(
          <>
            <Badge tone={statusTone} icon={health.status === 'UP' ? CheckCircle2 : AlertTriangle}>
              {health.status}
            </Badge>
            <Button variant="secondary" icon={RefreshCw} loading={refreshing} onClick={() => load(true)}>
              Run check again
            </Button>
          </>
        )}
      />

      {error && <Alert tone="error" title="Health check failed">{error}</Alert>}

      <div className="stats-grid">
        <StatCard
          label="Overall status"
          value={health.status}
          icon={ShieldCheck}
          tone={statusTone === 'success' ? 'success' : statusTone}
          hint={`Checked ${formatDateTime(health.checkedAt)}`}
        />
        <StatCard
          label="Database"
          value={db.status || 'Unknown'}
          icon={CheckCircle2}
          tone={db.status === 'UP' ? 'success' : 'danger'}
          hint={db.status === 'UP' ? `Ping ${db.pingMs} ms · ${db.name}` : 'Database unreachable'}
        />
        <StatCard
          label="Memory in use"
          value={`${memory.usedMb ?? 0} MB`}
          icon={Info}
          tone={memory.usagePercent > 85 ? 'warning' : 'brand'}
          hint={`${memory.usagePercent ?? 0}% of ${memory.maxMb ?? 0} MB max`}
        />
        <StatCard
          label="Process uptime"
          value={formatUptime(health.uptimeSeconds)}
          icon={Clock3}
          hint={`${health.runtime?.processors ?? '—'} CPU · ${health.runtime?.threads ?? '—'} threads · Java ${health.javaVersion}`}
        />
      </div>

      <div className="reports-grid">
        <Card title="Maintenance schedule" subtitle="Background jobs that keep loans, queues and notifications healthy">
          <Table>
            <thead><tr><th>Job</th><th>When</th><th>What it does</th></tr></thead>
            <tbody>
              {(health.maintenance || []).map((job) => (
                <tr key={job.name}>
                  <td><strong>{job.name}</strong></td>
                  <td><span className="badge badge--neutral">{job.schedule}</span></td>
                  <td className="cell-detail">{job.detail}</td>
                </tr>
              ))}
            </tbody>
          </Table>
        </Card>

        <Card title="Data consistency" subtitle="Copy, loan and waitlist invariants">
          {invariants.count === 0 ? (
            <Alert tone="success" title="No invariant violations">
              Every RESERVED/ISSUED copy matches its loan, no student has duplicate active loans, and no queue is
              stuck behind an available copy.
            </Alert>
          ) : (
            <>
              <Alert tone="warning" title={`${invariants.count} violation(s) found`}>
                A librarian can run repair from the dev tools (Repair stuck queues) if a queue is stuck.
              </Alert>
              <Table>
                <thead><tr><th>Type</th><th>Details</th></tr></thead>
                <tbody>
                  {(invariants.violations || []).map((v, i) => (
                    <tr key={`${v.type}-${i}`}>
                      <td><Badge tone="warning">{v.type}</Badge></td>
                      <td className="cell-detail">{v.details}</td>
                    </tr>
                  ))}
                </tbody>
              </Table>
            </>
          )}
        </Card>
      </div>

      <Card title="Collections and indexes" subtitle="Data stored in MongoDB and the indexes that speed up reads">
        {db.status !== 'UP' ? (
          <EmptyState icon={AlertTriangle} title="Collection list unavailable" description="The database did not answer the ping." />
        ) : (
          <Table>
            <thead><tr><th>Collection</th><th>Documents</th><th>Indexes</th></tr></thead>
            <tbody>
              {(db.collections || []).map((collection) => {
                const indexInfo = (health.indexes || []).find((idx) => idx.collection === collection.name);
                return (
                  <tr key={collection.name}>
                    <td><strong className="mono">{collection.name}</strong></td>
                    <td>{collection.documents}</td>
                    <td>
                      {indexInfo && indexInfo.names.length > 0
                        ? indexInfo.names.map((name) => (
                          <span className="badge badge--neutral mono" key={name} style={{ marginRight: 4, marginBottom: 4 }}>{name}</span>
                        ))
                        : <span className="cell-detail">_id only</span>}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </Table>
        )}
      </Card>

      <div className="reports-grid">
        <Card title="Database optimization" subtitle="What was added and why it helps">
          <ul className="inline-list">
            {(health.optimizations || []).map((opt) => (
              <li className="inline-row" key={opt.area}>
                <div>
                  <strong>{opt.area}</strong>
                  <div className="cell-detail">{opt.change}</div>
                  <div className="cell-detail">{opt.benefit}</div>
                </div>
              </li>
            ))}
          </ul>
        </Card>

        <Card title="Algorithms in use" subtitle="How the core operations stay correct and fast">
          <ul className="inline-list">
            {(health.algorithms || []).map((algo) => (
              <li className="inline-row" key={algo.name}>
                <div>
                  <strong>{algo.name}</strong>
                  <div className="cell-detail">{algo.where}</div>
                  <div className="cell-detail">{algo.detail}</div>
                </div>
              </li>
            ))}
          </ul>
        </Card>
      </div>

      <div className="reports-grid">
        <Card title="Integrations and security" subtitle="External links and protection in place">
          <ul className="inline-list">
            {(health.integrations || []).map((item) => (
              <li className="inline-row" key={item.name}>
                <div>
                  <strong>{item.name}</strong>
                  <div className="cell-detail">{item.detail}</div>
                </div>
                <Badge tone="info">{item.status}</Badge>
              </li>
            ))}
          </ul>
        </Card>

        <Card title="Configuration" subtitle="Business rules currently loaded from properties">
          <div className="health-config">
            {configEntries.map(([key, value]) => (
              <div className="inline-row" key={key}>
                <span className="cell-detail">{key.replace(/([A-Z])/g, ' $1').replace(/^./, (c) => c.toUpperCase())}</span>
                <strong>{formatValue(value)}</strong>
              </div>
            ))}
          </div>
        </Card>
      </div>

      <p className="cell-detail">
        Uptime {formatUptime(health.uptimeSeconds)} · {health.osName} · Reward store active · Open Library bridge controlled by configuration.
      </p>
    </div>
  );
}
