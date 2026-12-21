import { createContext, useContext, useEffect, useState, type ReactNode } from 'react';
import { loadDeployedCommit } from './version-api';

/** Commit of the running backend, from GET /version (docs/contract/get-version.md). */
const VersionContext = createContext<string | null>(null);

/** Loads the commit once (per `load` function) and gives it to every VersionFooter below. */
export function VersionProvider({
  children,
  load = loadDeployedCommit,
}: {
  children: ReactNode;
  load?: () => Promise<string | null>;
}) {
  const [commit, setCommit] = useState<string | null>(null);
  useEffect(() => {
    let active = true;
    void load().then((value) => {
      if (active) setCommit(value);
    });
    return () => {
      active = false;
    };
  }, [load]);
  return <VersionContext.Provider value={commit}>{children}</VersionContext.Provider>;
}

/** Page footer with the first 7 characters of the running commit; nothing until it is known. */
export function VersionFooter() {
  const commit = useContext(VersionContext);
  if (!commit) return null;
  return (
    <footer className="lk-footer">
      Phiên bản{' '}
      <code className="lk-footer__commit" title={commit}>
        {commit.slice(0, 7)}
      </code>
    </footer>
  );
}
