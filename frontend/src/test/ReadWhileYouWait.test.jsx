import React from 'react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import ReadWhileYouWait from '../components/ReadWhileYouWait';

const getBridgeForBook = vi.fn();
const markBridgeRead = vi.fn();
const openBridgeResource = vi.fn();
const requestLoan = vi.fn();
const success = vi.fn();
const error = vi.fn();

vi.mock('../api', () => ({
  getBridgeForBook: (...args) => getBridgeForBook(...args),
  markBridgeRead: (...args) => markBridgeRead(...args),
  openBridgeResource: (...args) => openBridgeResource(...args),
  requestLoan: (...args) => requestLoan(...args),
}));

vi.mock('../context/ToastContext', () => ({
  useToast: () => ({ success, error, info: vi.fn() }),
}));

const resource = {
  kind: 'RESOURCE',
  id: 'r1',
  resourceId: 'r1',
  title: 'Discrete Mathematics: An Open Introduction',
  description: 'A free textbook.',
  type: 'OPEN_ACCESS',
  url: 'https://example.org/discrete',
  source: 'Open Textbook Library',
  scope: 'BOOK',
  bookId: 'book1',
  alreadyRead: false,
};

describe('ReadWhileYouWait', () => {
  beforeEach(() => {
    getBridgeForBook.mockReset();
    markBridgeRead.mockReset();
    openBridgeResource.mockReset();
    requestLoan.mockReset();
    success.mockReset();
    error.mockReset();
  });

  it('shows a loading skeleton while resources are fetched', () => {
    getBridgeForBook.mockReturnValue(new Promise(() => {}));
    render(<ReadWhileYouWait bookId="book1" />);
    expect(screen.getByLabelText('Loading free reading material')).toBeInTheDocument();
  });

  it('shows the empty state when nothing is curated', async () => {
    getBridgeForBook.mockResolvedValue({ items: [] });
    render(<ReadWhileYouWait bookId="book1" />);
    expect(await screen.findByText('No free material for this book yet')).toBeInTheDocument();
  });

  it('shows a retryable error state', async () => {
    getBridgeForBook.mockRejectedValue(new Error('Bridge unavailable.'));
    render(<ReadWhileYouWait bookId="book1" />);
    expect(await screen.findByText('Could not load free reading material')).toBeInTheDocument();
    expect(screen.getByText('Bridge unavailable.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /retry/i })).toBeInTheDocument();
  });

  it('renders a resource and a same-subject available book', async () => {
    getBridgeForBook.mockResolvedValue({
      items: [resource, {
        kind: 'AVAILABLE_BOOK',
        id: 'book2',
        bookId: 'book2',
        title: 'Refactoring',
        subject: 'Computer Science',
        availableCopies: 2,
      }],
    });
    render(<ReadWhileYouWait bookId="book1" />);

    expect(await screen.findByText('Discrete Mathematics: An Open Introduction')).toBeInTheDocument();
    expect(screen.getByText('Open Textbook Library')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Mark as read/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Request this instead/i })).toBeInTheDocument();
    expect(screen.getByText(/Links open external sites/i)).toBeInTheDocument();
  });

  it('marks a resource read and updates the button state', async () => {
    getBridgeForBook.mockResolvedValue({ items: [resource] });
    markBridgeRead.mockResolvedValue({ pointsAwarded: 2, message: 'Marked as read. +2 points awarded.' });
    render(<ReadWhileYouWait bookId="book1" />);

    fireEvent.click(await screen.findByRole('button', { name: /Mark as read/i }));

    await waitFor(() => expect(markBridgeRead).toHaveBeenCalledWith('r1'));
    const readButton = await screen.findByRole('button', { name: 'Read' });
    expect(readButton).toBeDisabled();
    expect(success).toHaveBeenCalledWith('Marked as read. +2 points awarded.');
  });
});
