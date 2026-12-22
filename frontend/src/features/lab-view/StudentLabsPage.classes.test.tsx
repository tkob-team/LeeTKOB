import { act, fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiProblemError, type ApiClient } from '../../api/client';
import { ToastProvider } from '../../components/ui';
import { StudentLabsPage } from './StudentLabPage';

const { request } = vi.hoisted(() => ({ request: vi.fn<ApiClient['request']>() }));

vi.mock('../../api/client', async (importOriginal) => {
  const module = await importOriginal<typeof import('../../api/client')>();
  return { ...module, api: { request } };
});

const web = { id: 'c-web', name: 'Web nâng cao', inviteCode: null };
const testing = { id: 'c-test', name: 'Kiểm thử', inviteCode: null };
const lab = (id: string, title: string, classId?: string) => ({
  id,
  title,
  latestSubmissionId: null,
  ...(classId ? { classId } : {}),
});

const noClass = 'Bạn chưa vào lớp nào. Nhập mã mời để vào lớp.';
const loading = 'Đang tải danh sách lab…';

/** Answers GET /student/labs and GET /classes; a function is called for each request. */
function serve(labs: () => unknown, classes: () => unknown) {
  request.mockImplementation((path: string) => {
    if (path === '/student/labs') return Promise.resolve(labs());
    if (path === '/classes') return Promise.resolve().then(classes);
    return Promise.reject(new Error(`unexpected request ${path}`));
  });
}

function serverError(): never {
  throw new ApiProblemError({ type: 'about:blank', title: 'Server error', status: 500 });
}

function renderPage() {
  render(
    <ToastProvider>
      <MemoryRouter>
        <StudentLabsPage />
      </MemoryRouter>
    </ToastProvider>,
  );
}

const calls = (path: string) => request.mock.calls.filter(([called]) => called === path);
const linksIn = (element: HTMLElement) =>
  within(element)
    .getAllByRole('link')
    .map((link) => link.textContent);
const joinForm = () => screen.getByRole('form', { name: 'Vào lớp bằng mã mời' });

function expectBefore(first: HTMLElement, second: HTMLElement) {
  expect(first.compareDocumentPosition(second) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
}

describe('the labs of a student grouped by class', () => {
  beforeEach(() => {
    request.mockReset();
  });

  it('shows one section and one named table per class, labs in the order of the server', async () => {
    serve(
      () => [lab('1', 'Newest', web.id), lab('2', 'Middle', testing.id), lab('3', 'Old', web.id)],
      () => [web, testing],
    );
    renderPage();

    const first = await screen.findByRole('region', { name: 'Web nâng cao' });
    expect(within(first).getByRole('heading', { level: 2, name: 'Web nâng cao' })).toBeVisible();
    expect(
      linksIn(within(first).getByRole('table', { name: 'Danh sách lab của lớp Web nâng cao' })),
    ).toEqual(['Newest', 'Old']);
    const second = screen.getByRole('region', { name: 'Kiểm thử' });
    expect(
      linksIn(within(second).getByRole('table', { name: 'Danh sách lab của lớp Kiểm thử' })),
    ).toEqual(['Middle']);
    expect(screen.getAllByRole('table')).toHaveLength(2);
    expectBefore(second, joinForm());
    expect(calls('/student/labs')).toHaveLength(1);
    expect(calls('/classes')).toHaveLength(1);
  });

  it('names a class that has no lab', async () => {
    serve(
      () => [lab('1', 'Sorting', web.id)],
      () => [web, testing],
    );
    renderPage();
    const empty = await screen.findByRole('region', { name: 'Kiểm thử' });
    expect(within(empty).getByText('Lớp này chưa có lab nào.')).toBeVisible();
    expect(within(empty).queryByRole('table')).toBeNull();
    expect(screen.getByRole('link', { name: 'Sorting' })).toBeVisible();
  });

  it('asks a student without a class for an invite code, with the form first', async () => {
    serve(
      () => [],
      () => [],
    );
    renderPage();
    const note = await screen.findByText(noClass);
    expectBefore(joinForm(), note);
    expect(screen.queryByText('Lớp của bạn chưa có lab nào.')).toBeNull();
    expect(screen.queryByRole('table')).toBeNull();
  });

  it.each([
    ['fails', serverError],
    ['answers without names', () => [{ id: web.id }]],
    ['answers something else', () => ({})],
  ])('keeps every lab in the flat table when GET /classes %s', async (_, classes) => {
    serve(() => [lab('1', 'Sorting', web.id), lab('2', 'Graphs', testing.id)], classes);
    renderPage();
    expect(linksIn(await screen.findByRole('table', { name: 'Danh sách lab' }))).toEqual([
      'Sorting',
      'Graphs',
    ]);
    expect(screen.queryByRole('alert')).toBeNull();
    expect(screen.queryByText(noClass)).toBeNull();
    expect(calls('/classes')).toHaveLength(1);
  });

  it('keeps the old empty sentence when the classes cannot be read and there is no lab', async () => {
    serve(() => [], serverError);
    renderPage();
    expect(await screen.findByText('Lớp của bạn chưa có lab nào.')).toBeVisible();
    expect(screen.queryByText(noClass)).toBeNull();
  });

  it('lists labs of an unknown class, or of none, in the flat table below the classes', async () => {
    serve(
      () => [lab('1', 'Sorting', web.id), lab('2', 'Unknown', 'c-gone'), lab('3', 'Unnamed')],
      () => [web],
    );
    renderPage();
    expect(linksIn(await screen.findByRole('region', { name: 'Web nâng cao' }))).toEqual([
      'Sorting',
    ]);
    expect(linksIn(screen.getByRole('table', { name: 'Danh sách lab' }))).toEqual([
      'Unknown',
      'Unnamed',
    ]);
  });

  it.each([
    ['labs', [lab('1', 'Sorting', web.id)], [web], 'Web nâng cao'],
    ['no lab', [], [], noClass],
  ])('keeps the loading line until GET /classes answers (%s)', async (_, labs, classes, shown) => {
    let answer: (value: unknown) => void = () => undefined;
    const pending = new Promise((resolve) => {
      answer = resolve;
    });
    serve(
      () => labs,
      () => pending,
    );
    renderPage();
    await vi.waitFor(() => {
      expect(calls('/classes')).toHaveLength(1);
    });
    // Let any render caused by the labs alone happen before looking.
    await act(() => new Promise((resolve) => setTimeout(resolve, 0)));
    expect(screen.getByText(loading)).toBeVisible();
    expect(screen.queryByRole('table')).toBeNull();
    expect(screen.queryByText(noClass)).toBeNull();
    expect(screen.queryByText('Lớp của bạn chưa có lab nào.')).toBeNull();

    // A code typed while the list loads keeps its text and its focus.
    const input = screen.getByLabelText('Mã mời');
    input.focus();
    fireEvent.change(input, { target: { value: 'abc' } });
    act(() => {
      answer(classes);
    });
    expect(await screen.findByText(shown)).toBeVisible();
    expect(screen.queryByText(loading)).toBeNull();
    expect(screen.getByLabelText('Mã mời')).toBe(input);
    expect(input).toHaveValue('abc');
    expect(input).toHaveFocus();
  });

  it('shows the class just joined at once, even without a lab', async () => {
    let joined = false;
    request.mockImplementation((path: string) => {
      if (path === '/classes/join') {
        joined = true;
        return Promise.resolve(web);
      }
      return Promise.resolve(path === '/classes' && joined ? [web] : []);
    });
    renderPage();
    await screen.findByText(noClass);
    fireEvent.change(screen.getByLabelText('Mã mời'), { target: { value: 'A'.repeat(32) } });
    fireEvent.click(screen.getByRole('button', { name: 'Vào lớp' }));

    const section = await screen.findByRole('region', { name: 'Web nâng cao' });
    expect(within(section).getByText('Lớp này chưa có lab nào.')).toBeVisible();
    expect(screen.queryByText(noClass)).toBeNull();
    expectBefore(section, joinForm());
    expect(calls('/student/labs')).toHaveLength(2);
    expect(calls('/classes')).toHaveLength(2);
  });
});
