import React, { useCallback, useEffect, useState } from 'react';
import { BookOpen, Package, Star, Wallet } from './icons';
import { getMyRedemptions, getRewardStore, redeemReward } from '../api';
import { useToast } from '../context/ToastContext';
import { formatDateTime } from '../utils/format';
import {
  Alert, Badge, Button, ConfirmDialog, Modal, Skeleton,
} from './ui';

const ICON_BY_CODE = {
  BOOKMARK_SET: BookOpen,
  NOTEBOOK: BookOpen,
  TOTE_BAG: Package,
  MUG: Package,
  CAFE_GIFT_50: Wallet,
  BOOKSTORE_GIFT_100: Wallet,
};

function newRequestId() {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `req-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
}

/**
 * Popup reward store opened from the leaderboard.
 *
 * Redemption asks twice before spending points. The client creates one
 * idempotency key per redemption and reuses it on Retry, so a retry after a
 * network failure returns the same result and never deducts points twice.
 */
export default function RewardStoreModal({ open, onClose, onRedeemed }) {
  const toast = useToast();
  const [store, setStore] = useState(null);
  const [redemptions, setRedemptions] = useState([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [pending, setPending] = useState(null); // { item, requestId, stage: 1 | 2 }
  const [redeeming, setRedeeming] = useState(false);
  const [failed, setFailed] = useState(null); // error message kept with the same requestId for safe retry
  const [success, setSuccess] = useState(null);

  const load = useCallback(() => {
    setLoading(true);
    setError('');
    Promise.all([getRewardStore(), getMyRedemptions()])
      .then(([storeData, mine]) => {
        setStore(storeData);
        setRedemptions(mine || []);
      })
      .catch((e) => setError(e.message))
      .finally(() => setLoading(false));
  }, []);

  useEffect(() => {
    if (!open) return;
    setSuccess(null);
    setPending(null);
    setFailed(null);
    load();
  }, [open, load]);

  const startRedeem = (item) => {
    setSuccess(null);
    setFailed(null);
    // One fresh idempotency key per redemption attempt sequence.
    setPending({ item, requestId: newRequestId(), stage: 1 });
  };

  const confirmRedeem = async () => {
    if (!pending) return;
    setRedeeming(true);
    setFailed(null);
    try {
      const res = await redeemReward({ rewardCode: pending.item.code, requestId: pending.requestId });
      setSuccess(res);
      setPending(null);
      setStore((current) => (current ? { ...current, balance: res.balance } : current));
      setRedemptions((list) => [res.redemption, ...list]);
      toast.success(`Redeemed ${res.redemption.rewardName}. Code: ${res.redemption.code}`);
      onRedeemed?.();
    } catch (e) {
      // Keep pending (same requestId) so Retry is safe and cannot charge twice.
      setFailed(e.message || 'Network error. Press Retry to check the result safely.');
      // Re-read the real balance in case the server finished while the response was lost.
      getRewardStore().then(setStore).catch(() => {});
    } finally {
      setRedeeming(false);
    }
  };

  const closeAll = () => {
    if (redeeming) return;
    setPending(null);
    setFailed(null);
    onClose();
  };

  const balance = store?.balance ?? 0;
  const items = store?.items || [];

  return (
    <>
      <Modal
        open={open}
        onClose={closeAll}
        size="lg"
        title="Reward store"
        description="Turn reading points into accessories and gift cards. Points come off your balance and leaderboard total right away."
        footer={<Button variant="secondary" onClick={closeAll} disabled={redeeming}>Close</Button>}
      >
        <div className="reward-balance">
          <Badge tone="accent" icon={Star}>{balance} points available</Badge>
          <span className="cell-detail">Points are earned from on-time returns (10), approved reflections (20) and SmartBridge reading (2).</span>
        </div>

        {error && (
          <Alert tone="error" title="Could not load the reward store" action={<Button size="sm" variant="secondary" onClick={load}>Retry</Button>}>
            {error}
          </Alert>
        )}

        {success && (
          <Alert tone="success" title={`${success.redemption.rewardName} redeemed`}>
            <div>{success.redemption.costPoints} points were deducted. Your new balance is {success.balance} points.</div>
            <div>Code <strong className="mono">{success.redemption.code}</strong> · {success.redemption.fulfillment}.</div>
            {success.replayed && <div>This was a retry of an already completed redemption.</div>}
          </Alert>
        )}

        {loading && !store ? (
          <div className="reward-grid">
            {Array.from({ length: 4 }).map((_, i) => (
              <div className="reward-card" key={i}>
                <Skeleton width="60%" height={14} />
                <Skeleton width="90%" height={10} />
                <Skeleton width="40%" height={22} />
              </div>
            ))}
          </div>
        ) : (
          <div className="reward-grid">
            {items.map((item) => {
              const Icon = ICON_BY_CODE[item.code] || Star;
              const affordable = balance >= item.costPoints;
              return (
                <article className="reward-card" key={item.code}>
                  <div className="reward-card__head">
                    <span className="reward-card__icon"><Icon size={18} aria-hidden="true" /></span>
                    <Badge tone="neutral">{item.category}</Badge>
                  </div>
                  <h3>{item.name}</h3>
                  <p className="cell-detail">{item.description}</p>
                  <div className="reward-card__meta">
                    <strong>{item.costPoints} pts</strong>
                    <span className="cell-detail">{item.fulfillment}</span>
                  </div>
                  <Button
                    size="sm"
                    variant={affordable ? 'primary' : 'secondary'}
                    disabled={!affordable || redeeming}
                    onClick={() => startRedeem(item)}
                  >
                    {affordable ? `Redeem · ${item.costPoints} pts` : `Need ${item.costPoints - balance} more pts`}
                  </Button>
                </article>
              );
            })}
          </div>
        )}

        {redemptions.length > 0 && (
          <div className="reward-history">
            <h3>Your recent redemptions</h3>
            <ul className="inline-list">
              {redemptions.slice(0, 5).map((r) => (
                <li className="inline-row" key={r.id || r.requestId}>
                  <span>
                    <strong>{r.rewardName}</strong>
                    <span className="cell-detail"> · {formatDateTime(r.redeemedAt)}</span>
                  </span>
                  <span className="row" style={{ gap: 8 }}>
                    <span className="mono">{r.code}</span>
                    <span className="text-danger">−{r.costPoints} pts</span>
                  </span>
                </li>
              ))}
            </ul>
          </div>
        )}
      </Modal>

      {/* First confirmation: choose to spend the points. */}
      <ConfirmDialog
        open={Boolean(pending) && pending.stage === 1}
        onClose={() => setPending(null)}
        onConfirm={() => setPending((p) => (p ? { ...p, stage: 2 } : p))}
        title={`Redeem ${pending?.item?.name || 'reward'}?`}
        message={pending
          ? `${pending.item.name} costs ${pending.item.costPoints} points. Your balance is ${balance} points.`
          : ''}
        confirmLabel="Continue"
        cancelLabel="Not now"
        variant="primary"
      />

      {/* Second confirmation: final check before points are deducted. */}
      <ConfirmDialog
        open={Boolean(pending) && pending.stage === 2}
        onClose={() => { if (!redeeming) setPending(null); }}
        onConfirm={confirmRedeem}
        loading={redeeming}
        title="Confirm this redemption"
        message={pending
          ? `Final check: ${pending.item.costPoints} points will be deducted now. You will have ${balance - pending.item.costPoints} points left. This cannot be undone.`
          : ''}
        confirmLabel={pending ? `Yes, redeem for ${pending.item.costPoints} pts` : 'Yes, redeem'}
        cancelLabel="Cancel"
        variant="primary"
      />

      {/* Network-failure safeguard: retry with the same requestId, never a new charge. */}
      <ConfirmDialog
        open={Boolean(failed) && Boolean(pending)}
        onClose={() => {
          if (redeeming) return;
          setFailed(null);
          setPending(null);
          load();
        }}
        onConfirm={confirmRedeem}
        loading={redeeming}
        title="Redemption not confirmed"
        message={(
          <span>
            {failed} No points are charged twice: Retry reuses the same request id, so the server
            returns the original result if it already finished.
          </span>
        )}
        confirmLabel="Retry safely"
        cancelLabel="Close"
        variant="primary"
      />
    </>
  );
}
