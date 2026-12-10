import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { getModule, getSection, tableOfContents } from '../../lib/modules/store';
import type { BookSection, ModuleInfo } from '../../lib/modules/types';
import { Button, EmptyState, IconButton, PageHeader, Spinner } from '../../ui';
import { ModuleText } from './ModuleText';
import s from './library.module.css';

/** A Markdown / text book kept in the module library: its table of contents, then one section at a time. */
export function ModuleBookPage() {
  const { id = '', section } = useParams();
  const navigate = useNavigate();
  const [mod, setMod] = useState<ModuleInfo | null | undefined>(undefined);
  const [toc, setToc] = useState<Omit<BookSection, 'text'>[]>([]);
  const [body, setBody] = useState<BookSection | null>(null);
  const index = section === undefined ? undefined : Number(section);

  useEffect(() => {
    let live = true;
    void (async () => {
      const m = (await getModule(id)) ?? null;
      const t = m && m.type === 'BOOK' ? await tableOfContents(m) : [];
      if (!live) return;
      setMod(m && m.type === 'BOOK' ? m : null);
      setToc(t);
    })();
    return () => {
      live = false;
    };
  }, [id]);

  useEffect(() => {
    let live = true;
    setBody(null);
    if (!mod || index === undefined || !Number.isInteger(index)) return;
    void getSection(mod, index).then((b) => live && setBody(b ?? null));
    return () => {
      live = false;
    };
  }, [mod, index]);

  if (mod === undefined) {
    return (
      <div className={s.center}>
        <Spinner />
      </div>
    );
  }
  if (mod === null) {
    return (
      <div className={s.page}>
        <EmptyState icon="read" title="Book not found" description="It may have been removed from this device." action={<Button to="/library">Back to the library</Button>} />
      </div>
    );
  }

  const enc = encodeURIComponent(mod.id);
  return (
    <div className={s.page}>
      <PageHeader
        title={mod.name}
        subtitle="Stored on this device"
        actions={<IconButton icon="arrow-left" label="Back to the library" size="sm" to={index === undefined ? '/library' : `/library/book/${enc}`} />}
      />
      {index === undefined ? (
        <nav aria-label="Table of contents">
          <ul className={s.toc}>
            {toc.map((t) => (
              <li key={t.index} style={{ paddingLeft: Math.min(t.level - 1, 4) * 16 }}>
                <Link className={s.tocLink} to={`/library/book/${enc}/${t.index}`}>
                  {t.title}
                </Link>
              </li>
            ))}
          </ul>
        </nav>
      ) : body ? (
        <>
          <h2 className={s.name}>{body.title}</h2>
          <ModuleText raw={body.text} />
          <div className={s.pager}>
            <Button variant="tonal" disabled={index <= 0} onClick={() => navigate(`/library/book/${enc}/${index - 1}`)}>
              Previous
            </Button>
            <Button variant="tonal" disabled={index >= toc.length - 1} onClick={() => navigate(`/library/book/${enc}/${index + 1}`)}>
              Next
            </Button>
          </div>
        </>
      ) : (
        <div className={s.center}>
          <Spinner />
        </div>
      )}
    </div>
  );
}
