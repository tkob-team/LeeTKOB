import { useState } from 'react';

/** Rows per page of a list that is loaded whole and paged in the browser. */
export const LIST_PAGE_SIZE = 10;

export interface Paging<T> {
  /** The items of the current page. */
  visible: T[];
  /** 0-based and always an existing page, also right after the list got shorter. */
  page: number;
  pageCount: number;
  total: number;
  setPage: (page: number) => void;
}

/**
 * Client-side paging of a list that is already loaded. Reloading the list keeps the page; when
 * the list gets shorter the page falls back to the last one that still exists. Each new
 * `revealId` (an item that was just created) opens the page that holds the item, once, as soon
 * as the list contains it.
 */
export function usePaging<T extends { id: string }>(
  items: readonly T[],
  size: number = LIST_PAGE_SIZE,
  revealId?: string,
): Paging<T> {
  const [stored, setPage] = useState(0);
  const [revealed, setRevealed] = useState<string>();
  const pageCount = Math.max(1, Math.ceil(items.length / size));
  let page = Math.min(stored, pageCount - 1);
  if (revealId !== undefined && revealId !== revealed) {
    const index = items.findIndex((item) => item.id === revealId);
    if (index >= 0) {
      page = Math.floor(index / size);
      setRevealed(revealId);
    }
  }
  // Adjusted while rendering, so a page that no longer exists is never shown.
  if (page !== stored) setPage(page);
  return {
    visible: items.slice(page * size, (page + 1) * size),
    page,
    pageCount,
    total: items.length,
    setPage,
  };
}
