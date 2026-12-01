# SmartBridge — two-minute demo

SmartBridge is the temporary digital-access bridge for physical books that are unavailable. Librarians
curate legal, free links; students see “Read while you wait” only for active, approved resources. Nothing
is uploaded or hosted by SmartLib.

## Before you start

Use a **fresh dev database** so the seed includes the SmartBridge demo state:

```bash
cd backend
SPRING_PROFILES_ACTIVE=dev \
SPRING_DATA_MONGODB_DATABASE=smartlib_bridge_demo \
PORT=8080 \
JAVA_HOME=/opt/homebrew/opt/openjdk@21 \
mvn spring-boot:run
```

Open **http://localhost:5173** and use password **`Password123`** for every account:

| Account | Role |
|---|---|
| `meera@smartlib.test` | Librarian |
| `aarav@smartlib.test` | Student A |
| `diya@smartlib.test` | Student B |

The fresh seed has 300 SmartBridge resources across 300 books. *The Making of the English Working Class*
is unavailable, has one waiting student, and deliberately has **no** resource yet — that is the curation
gap.

## 0:00–0:20 — Librarian sees the gap

1. Log in as **Meera** and open **SmartBridge** in the librarian navigation (`/librarian/bridge`).
2. Point out **Active resources 300**, **Books covered 243**, and the **Curation to-do** item:
   *The Making of the English Working Class · History · 1 waiting*.

## 0:20–0:50 — Add a resource with Open Library

1. Click **Add resource** on that curation item. The book is already selected.
2. Click **Find open-access match**. The helper shows one Open Library result with a **HIGH** confidence
   badge (ISBN match).
3. Select the suggestion. Title, URL and source are prefilled and remain editable.
4. Click **Save resource**. The curation to-do count drops to **0**, and the waiting student receives one
   `BRIDGE_AVAILABLE` notification.

> If the external API is unavailable, the same button shows “Suggestions are unavailable right now” and
> saves nothing. The librarian can still paste a legal URL manually.

## 0:50–1:15 — Student A takes the last copy

1. Log out, then log in as **Aarav**.
2. Open **Catalogue** and choose **Calculus: Early Transcendentals** (one copy available).
3. Click **Request**. The copy is reserved and the card shows **Ready for pickup**.

## 1:15–1:45 — Student B joins the queue

1. Log out, then log in as **Diya**.
2. Request the same book. It is now unavailable, so the request becomes **WAITLISTED**.
3. The success message includes **See free reading material** because the response has
   `bridgeAvailable: true`; Diya also has one **“Free reading while you wait”** notification.
4. Open **My loans → Waitlisted**, expand **Free reading** on the waitlisted card, and point out the
   librarian-curated subject resources plus same-subject books marked **Available now**.

## 1:45–2:00 — Open, mark read, and stop double-awarding

1. Click **Open** on a resource. It opens in a new tab with `noopener noreferrer`; the click count rises.
2. Click **Mark as read (+2 pts)**. A success toast reports the award and the button changes to **Read**.
3. Try the same resource again: there is no award button left, and a direct duplicate request returns
   **409 “Already marked as read.”** The daily cap is 6 points (three resources at 2 points each).
4. Open **Dashboard**: the **SmartBridge** card shows 1 resource read and 2 bonus points.

## Reset / optional checks

- The demo mutates loans, clicks, reads and notifications. Drop the demo database and restart the backend
  for a clean run.
- Student and librarian role gates are deliberate: a student calling `/api/bridge/resources` gets **403**;
  a librarian calling `/mark-read` gets **403**; student responses never contain `addedBy`.
- Only `http://` and `https://` links are accepted. `javascript:`, `data:` and other schemes are rejected
  in the add/edit dialog and by the backend.
