import { fireEvent, render, screen, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { Pagination } from './Pagination';
import { usePaging } from './use-paging';

const items = (count: number, from = 1) =>
  Array.from({ length: count }, (_, i) => ({ id: `n${String(from + i)}` }));

function List({
  list,
  label = 'Danh sách A',
  revealId,
}: {
  list: { id: string }[];
  label?: string;
  revealId?: string;
}) {
  const paging = usePaging(list, 10, revealId);
  return (
    <section aria-label={label}>
      <ul>
        {paging.visible.map((item) => (
          <li key={item.id}>{item.id}</li>
        ))}
      </ul>
      <Pagination label={label} paging={paging} />
    </section>
  );
}

const shown = () => screen.getAllByRole('listitem').map((li) => li.textContent);
const previous = () => screen.getByRole('button', { name: 'Trang trước: Danh sách A' });
const next = () => screen.getByRole('button', { name: 'Trang sau: Danh sách A' });

describe('Pagination with usePaging', () => {
  it.each([0, 1, 10])('shows no bar for %i items', (count) => {
    render(<List list={items(count)} />);
    expect(screen.queryByRole('navigation')).toBeNull();
    expect(screen.queryAllByRole('listitem')).toHaveLength(count);
  });

  it('moves between pages, says where it is and locks the buttons at the ends', () => {
    render(<List list={items(47)} />);
    expect(shown()).toEqual(items(10).map((i) => i.id));
    expect(screen.getByText('Trang 1/5 · 47 mục')).toBeVisible();
    expect(previous()).toBeDisabled();
    expect(previous()).toHaveTextContent(/^Trang trước$/);

    fireEvent.click(next());
    expect(screen.getByText('Trang 2/5 · 47 mục')).toBeVisible();
    expect(shown()[0]).toBe('n11');
    for (let i = 0; i < 3; i += 1) fireEvent.click(next());
    expect(shown()).toEqual(items(7, 41).map((i) => i.id));
    expect(next()).toBeDisabled();
    fireEvent.click(previous());
    expect(screen.getByText('Trang 4/5 · 47 mục')).toBeVisible();
  });

  it('keeps the focus in the bar when the pressed button becomes disabled', () => {
    render(<List list={items(11)} />);
    next().focus();
    fireEvent.click(next());
    expect(next()).toBeDisabled();
    expect(previous()).toHaveFocus();
    fireEvent.click(previous());
    expect(next()).toHaveFocus();
  });

  it('keeps the page when the list is loaded again', () => {
    const { rerender } = render(<List list={items(25)} />);
    fireEvent.click(next());
    rerender(<List list={items(26)} />);
    expect(screen.getByText('Trang 2/3 · 26 mục')).toBeVisible();
    expect(shown()[0]).toBe('n11');
  });

  it('falls back to the last page that exists, and stays there when the list grows', () => {
    const { rerender } = render(<List list={items(25)} />);
    fireEvent.click(next());
    fireEvent.click(next());
    rerender(<List list={items(20)} />);
    expect(screen.getByText('Trang 2/2 · 20 mục')).toBeVisible();
    expect(shown()[0]).toBe('n11');
    rerender(<List list={items(30)} />);
    expect(screen.getByText('Trang 2/3 · 30 mục')).toBeVisible();
    rerender(<List list={items(3)} />);
    expect(shown()).toEqual(['n1', 'n2', 'n3']);
    expect(screen.queryByRole('navigation')).toBeNull();
  });

  it('opens the page of a revealed item once, when the list contains it', () => {
    const { rerender } = render(<List list={items(12)} revealId="n25" />);
    expect(shown()[0]).toBe('n1');
    rerender(<List list={items(25)} revealId="n25" />);
    expect(shown()).toContain('n25');
    fireEvent.click(previous());
    rerender(<List list={items(26)} revealId="n25" />);
    expect(screen.getByText('Trang 2/3 · 26 mục')).toBeVisible();
  });

  it('names the buttons after their list and pages each list on its own', () => {
    render(
      <>
        <List list={items(11)} />
        <List list={items(12)} label="Danh sách B" />
      </>,
    );
    fireEvent.click(screen.getByRole('button', { name: 'Trang sau: Danh sách B' }));
    const [a, b] = [
      screen.getByRole('region', { name: 'Danh sách A' }),
      screen.getByRole('region', { name: 'Danh sách B' }),
    ];
    expect(within(a).getByText('Trang 1/2 · 11 mục')).toBeVisible();
    expect(within(b).getByText('Trang 2/2 · 12 mục')).toBeVisible();
    expect(screen.getByRole('navigation', { name: 'Phân trang: Danh sách B' })).toBeVisible();
  });
});

it('puts the position first, then the previous and the next button in tab order', () => {
  render(<List list={items(25)} />);
  const bar = screen.getByRole('navigation', { name: 'Phân trang: Danh sách A' });
  expect(bar).toHaveClass('lk-pagination');
  expect(bar).toHaveTextContent(/^Trang 1\/3 · 25 mụcTrang trướcTrang sau$/);
  expect(within(bar).getAllByRole('button')).toEqual([previous(), next()]);
  expect(previous().parentElement).toHaveClass('lk-pagination__buttons');
  expect(within(bar).getByText('Trang 1/3 · 25 mục')).toHaveAttribute('aria-live', 'polite');
});
