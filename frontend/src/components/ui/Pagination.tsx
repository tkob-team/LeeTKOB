import { useEffect, useRef } from 'react';
import { Button } from './Button';
import type { Paging } from './use-paging';

export interface PaginationProps {
  /** Names the list ("Danh sách lớp"), so two lists on one page have different buttons. */
  label: string;
  paging: Pick<Paging<unknown>, 'page' | 'pageCount' | 'total' | 'setPage'>;
}

/** "Trang 2/5 · 47 mục", "Trang trước", "Trang sau"; nothing when the list fits on one page. */
export function Pagination({ label, paging }: PaginationProps) {
  const { page, pageCount, total, setPage } = paging;
  const previous = useRef<HTMLButtonElement>(null);
  const next = useRef<HTMLButtonElement>(null);
  /** The button pressed last, until the page it asked for is shown. */
  const pressed = useRef<'previous' | 'next'>(undefined);

  // The first and the last page disable the button just pressed: keep the focus in the bar.
  useEffect(() => {
    if (pressed.current === 'previous' && page === 0) next.current?.focus();
    if (pressed.current === 'next' && page === pageCount - 1) previous.current?.focus();
    pressed.current = undefined;
  }, [page, pageCount]);

  if (pageCount <= 1) return null;

  return (
    <nav className="lk-pagination" aria-label={`Phân trang: ${label}`}>
      <span aria-live="polite">
        Trang {page + 1}/{pageCount} · {total} mục
      </span>
      <div className="lk-pagination__buttons">
        <Button
          ref={previous}
          aria-label={`Trang trước: ${label}`}
          disabled={page === 0}
          onClick={() => {
            pressed.current = 'previous';
            setPage(page - 1);
          }}
        >
          Trang trước
        </Button>
        <Button
          ref={next}
          aria-label={`Trang sau: ${label}`}
          disabled={page + 1 >= pageCount}
          onClick={() => {
            pressed.current = 'next';
            setPage(page + 1);
          }}
        >
          Trang sau
        </Button>
      </div>
    </nav>
  );
}
