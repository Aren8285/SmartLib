import React from 'react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import LibrarianBridgePage from '../pages/LibrarianBridgePage';

const getBridgeResources = vi.fn();
const getBridgeStats = vi.fn();
const getBooks = vi.fn();
const getSubjects = vi.fn();
const createBridgeResource = vi.fn();
const updateBridgeResource = vi.fn();
const deleteBridgeResource = vi.fn();
const suggestBridgeResources = vi.fn();

vi.mock('../api', () => ({
  getBridgeResources: (...args) => getBridgeResources(...args),
  getBridgeStats: (...args) => getBridgeStats(...args),
  getBooks: (...args) => getBooks(...args),
  getSubjects: (...args) => getSubjects(...args),
  createBridgeResource: (...args) => createBridgeResource(...args),
  updateBridgeResource: (...args) => updateBridgeResource(...args),
  deleteBridgeResource: (...args) => deleteBridgeResource(...args),
  suggestBridgeResources: (...args) => suggestBridgeResources(...args),
}));

vi.mock('../context/ToastContext', () => ({
  useToast: () => ({ success: vi.fn(), error: vi.fn(), info: vi.fn() }),
}));

const envelope = (items) => ({ items, page: 0, size: 10, totalItems: items.length, totalPages: 1 });

describe('LibrarianBridgePage', () => {
  beforeEach(() => {
    getBridgeResources.mockReset().mockResolvedValue(envelope([]));
    getBridgeStats.mockReset().mockResolvedValue({
      byType: {}, mostOpened: [], booksWithResources: 0, curationTodo: [],
    });
    getBooks.mockReset().mockResolvedValue(envelope([{
      id: 'book1', title: 'Clean Code', author: 'Robert C. Martin', subject: 'Computer Science',
    }]));
    getSubjects.mockReset().mockResolvedValue(['Computer Science']);
    createBridgeResource.mockReset();
    updateBridgeResource.mockReset();
    deleteBridgeResource.mockReset();
    suggestBridgeResources.mockReset();
  });

  it('rejects a javascript URL with a clear client-side message', async () => {
    render(<LibrarianBridgePage />);

    await waitFor(() => expect(getBridgeResources).toHaveBeenCalled());
    fireEvent.click(screen.getByRole('button', { name: /Add resource/i }));

    const dialog = await screen.findByRole('dialog');
    await within(dialog).findByRole('option', { name: /Clean Code/i });
    fireEvent.change(within(dialog).getByLabelText('Book'), { target: { value: 'book1' } });
    fireEvent.change(within(dialog).getByLabelText('Title'), { target: { value: 'A free link' } });
    fireEvent.change(within(dialog).getByLabelText('URL'), { target: { value: 'javascript:alert(1)' } });
    fireEvent.click(within(dialog).getByRole('button', { name: /Save resource/i }));

    expect(await within(dialog).findByText('URL must start with http:// or https://.')).toBeInTheDocument();
    expect(createBridgeResource).not.toHaveBeenCalled();
  });
});
