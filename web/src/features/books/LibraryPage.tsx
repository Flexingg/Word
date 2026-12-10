import { useEffect, useMemo, useRef, useState } from 'react';
import { useNavigate } from 'react-router';
import { useAuth } from '../../auth/AuthContext';
import { useCollection } from '../../data';
import {
  deletePersonalBook,
  downloadPersonalBook,
  listPersonalCloudBooks,
  uploadPersonalBook,
  type CloudBookMeta,
} from '../../lib/books/cloud';
import { parseEpubBook } from '../../lib/books/epub';
import { deleteBook, getAllBookChapters, saveBook, useLocalBooks, type LocalBookMeta } from '../../lib/books/store';
import { parseTextBook } from '../../lib/books/txt';
import { toast } from '../../lib/stores';
import { Button, Card, EmptyState, Icon, IconButton, PageHeader, Sheet, Spinner } from '../../ui';
import { whoOf } from '../circles/api';
import { shareBookToCircle } from '../circles/api2';
import { useMyCircles } from '../circles/hooks';
import s from './books.module.css';

const fail = (what: string) => (e: unknown) =>
  toast(`${what}: ${e instanceof Error ? e.message : String(e)}`, { kind: 'error' });

export function LibraryPage() {
  const { user } = useAuth();
  const navigate = useNavigate();
  const { books, loading } = useLocalBooks();
  const progressCol = useCollection('bookProgress');
  const circles = useMyCircles();
  const fileInput = useRef<HTMLInputElement>(null);

  const [dragging, setDragging] = useState(false);
  const [importing, setImporting] = useState(false);
  const [syncingId, setSyncingId] = useState<string | null>(null);
  const [shareBook, setShareBook] = useState<LocalBookMeta | null>(null);
  const [sharingCid, setSharingCid] = useState<string | null>(null);
  const [cloudBooks, setCloudBooks] = useState<CloudBookMeta[]>([]);
  const [loadingCloud, setLoadingCloud] = useState(false);
  const [downloadingCloudId, setDownloadingCloudId] = useState<string | null>(null);

  const progressByBook = useMemo(
    () => new Map(progressCol.docs.map((d) => [d.id, d])),
    [progressCol.docs],
  );

  const localIds = useMemo(() => new Set(books.map((b) => b.id)), [books]);

  const refreshCloud = () => {
    if (!user) return;
    setLoadingCloud(true);
    listPersonalCloudBooks(user.uid)
      .then((list) => setCloudBooks(list))
      .catch(() => setCloudBooks([]))
      .finally(() => setLoadingCloud(false));
  };

  useEffect(() => {
    refreshCloud();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [user?.uid]);

  const importFiles = async (files: FileList | File[]) => {
    const list = Array.from(files);
    if (list.length === 0) return;
    setImporting(true);
    try {
      let lastId: string | null = null;
      for (const file of list) {
        const lower = file.name.toLowerCase();
        const parsed = lower.endsWith('.epub')
          ? await parseEpubBook(new Uint8Array(await file.arrayBuffer()), file.name)
          : await parseTextBook(await file.text(), file.name);
        await saveBook(
          {
            id: parsed.id,
            title: parsed.title,
            author: parsed.author,
            language: parsed.language,
            about: parsed.about,
            format: parsed.format,
            contentHash: parsed.contentHash,
            sectionCount: parsed.chapters.length,
            toc: parsed.toc,
            importedAt: Date.now(),
            cloudSynced: false,
          },
          parsed.chapters,
        );
        lastId = parsed.id;
        toast(`Imported ${parsed.title}`, { kind: 'success' });
      }
      if (list.length === 1 && lastId) {
        navigate(`/books/${lastId}/0`);
      }
    } catch (e) {
      fail('Import failed')(e);
    } finally {
      setImporting(false);
      if (fileInput.current) fileInput.current.value = '';
    }
  };

  const toggleCloudSync = async (book: LocalBookMeta) => {
    if (!user) return;
    setSyncingId(book.id);
    try {
      if (book.cloudSynced) {
        await deletePersonalBook(user.uid, book.id);
        toast(`Removed ${book.title} from cloud sync`, { kind: 'success' });
      } else {
        const chapters = await getAllBookChapters(book.id);
        await uploadPersonalBook(user.uid, book, chapters);
        toast(`Synced ${book.title} across your devices`, { kind: 'success' });
      }
      refreshCloud();
    } catch (e) {
      fail('Cloud sync failed')(e);
    } finally {
      setSyncingId(null);
    }
  };

  const doShareToCircle = async (cid: string) => {
    if (!user || !shareBook) return;
    setSharingCid(cid);
    try {
      const chapters = await getAllBookChapters(shareBook.id);
      await shareBookToCircle(cid, whoOf(user), shareBook, chapters);
      toast(`Shared ${shareBook.title} to circle`, { kind: 'success' });
      setShareBook(null);
    } catch (e) {
      fail('Could not share book')(e);
    } finally {
      setSharingCid(null);
    }
  };

  const removeLocal = async (book: LocalBookMeta) => {
    if (!window.confirm(`Remove "${book.title}" from this device? Your highlights and notes stay synced.`)) return;
    try {
      await deleteBook(book.id);
      toast(`Removed ${book.title}`, { kind: 'success' });
    } catch (e) {
      fail('Could not delete book')(e);
    }
  };

  const downloadFromCloud = async (meta: CloudBookMeta) => {
    if (!user) return;
    setDownloadingCloudId(meta.id);
    try {
      const saved = await downloadPersonalBook(user.uid, meta.id);
      if (!saved) throw new Error('Book not found in cloud');
      toast(`Downloaded ${meta.title}`, { kind: 'success' });
    } catch (e) {
      fail('Download failed')(e);
    } finally {
      setDownloadingCloudId(null);
    }
  };

  const cloudOnly = cloudBooks.filter((b) => !localIds.has(b.id));

  return (
    <div className={`${s.page} ${s.libraryPage}`}>
      <PageHeader
        title="Books"
        subtitle="Import EPUB, TXT, or Markdown books to read, highlight, and cross-reference with Scripture"
      />

      <div
        className={`${s.dropzone} ${dragging ? s.dropzoneActive : ''}`}
        onDragOver={(e) => {
          e.preventDefault();
          setDragging(true);
        }}
        onDragLeave={() => setDragging(false)}
        onDrop={(e) => {
          e.preventDefault();
          setDragging(false);
          void importFiles(e.dataTransfer.files);
        }}
      >
        <Icon name="read" size={26} />
        <p className={s.muted}>Drop an .epub, .txt, or .md file here, or choose from your device</p>
        <input
          ref={fileInput}
          type="file"
          accept=".epub,.txt,.md,.markdown"
          multiple
          hidden
          onChange={(e) => e.target.files && void importFiles(e.target.files)}
        />
        <Button icon="plus" loading={importing} onClick={() => fileInput.current?.click()}>
          Import book
        </Button>
      </div>

      <section className={s.section} aria-label="On this device">
        <div className={s.sectionHead}>
          <h2 className={s.sectionTitle}>On this device</h2>
          <span className={s.small}>{books.length} {books.length === 1 ? 'book' : 'books'}</span>
        </div>

        {loading ? (
          <div className={s.center}><Spinner /></div>
        ) : books.length === 0 ? (
          <EmptyState
            icon="read"
            title="No books imported yet"
            description="Import an EPUB, TXT, or Markdown file to read it alongside the Bible with highlights, notes, and cross-links."
          />
        ) : (
          <ul className={s.list}>
            {books.map((book) => {
              const prog = progressByBook.get(book.id);
              const readCount = prog?.readSections?.length ?? 0;
              const pct = book.sectionCount > 0 ? Math.min(100, Math.round((readCount / book.sectionCount) * 100)) : 0;
              const resumeSec = prog ? Math.min(prog.section, Math.max(0, book.sectionCount - 1)) : 0;
              const resumeBlock = prog && prog.block > 0 ? `?block=${prog.block}` : '';
              return (
                <li key={book.id}>
                  <Card variant="surface" className={s.bookCard}>
                    <div className={s.bookHead}>
                      <div className={s.grow}>
                        <h3 className={s.bookTitle}>{book.title}</h3>
                        <p className={s.muted}>
                          {[
                            book.author,
                            `${book.sectionCount} ${book.sectionCount === 1 ? 'section' : 'sections'}`,
                            readCount > 0 ? `${readCount}/${book.sectionCount} read` : null,
                          ]
                            .filter(Boolean)
                            .join(' · ')}
                        </p>
                      </div>
                      <IconButton icon="trash" label={`Remove ${book.title}`} size="sm" onClick={() => void removeLocal(book)} />
                    </div>
                    {readCount > 0 && (
                      <div className={s.progressTrack} aria-label={`${pct}% read`}>
                        <div className={s.progressFill} style={{ width: `${pct}%` }} />
                      </div>
                    )}
                    <div className={s.actions}>
                      <Button size="sm" icon="read" to={`/books/${book.id}/${resumeSec}${resumeBlock}`}>
                        {prog ? 'Continue' : 'Open'}
                      </Button>
                      {user && (
                        <Button
                          size="sm"
                          variant={book.cloudSynced ? 'tonal' : 'ghost'}
                          icon={book.cloudSynced ? 'cloud' : 'cloud-off'}
                          loading={syncingId === book.id}
                          onClick={() => void toggleCloudSync(book)}
                        >
                          {book.cloudSynced ? 'Synced across devices' : 'Sync across my devices'}
                        </Button>
                      )}
                      {circles.data.length > 0 && (
                        <Button size="sm" variant="ghost" icon="share" onClick={() => setShareBook(book)}>
                          Share to Circle…
                        </Button>
                      )}
                    </div>
                  </Card>
                </li>
              );
            })}
          </ul>
        )}
      </section>

      {user && (loadingCloud || cloudOnly.length > 0) && (
        <section className={s.section} aria-label="Cloud library">
          <div className={s.sectionHead}>
            <h2 className={s.sectionTitle}>Synced in your cloud</h2>
            <IconButton icon="refresh" label="Refresh cloud library" size="sm" onClick={refreshCloud} />
          </div>
          {loadingCloud ? (
            <Spinner />
          ) : (
            <ul className={s.list}>
              {cloudOnly.map((b) => (
                <li key={b.id}>
                  <Card variant="surface" className={s.bookHead}>
                    <div className={s.grow}>
                      <h3 className={s.bookTitle}>{b.title}</h3>
                      <p className={s.muted}>
                        {[b.author, `${b.sectionCount} ${b.sectionCount === 1 ? 'section' : 'sections'}`].filter(Boolean).join(' · ')}
                      </p>
                    </div>
                    <Button
                      size="sm"
                      variant="tonal"
                      icon="download"
                      loading={downloadingCloudId === b.id}
                      onClick={() => void downloadFromCloud(b)}
                    >
                      Download
                    </Button>
                  </Card>
                </li>
              ))}
            </ul>
          )}
        </section>
      )}

      <Sheet open={shareBook !== null} onClose={() => setShareBook(null)} title={`Share "${shareBook?.title ?? ''}" to Circle`} size="auto">
        <div className={s.form}>
          <p className={s.muted}>Choose a circle to share this book with. Members will be able to download and read it, share highlights, and add cross-links.</p>
          <ul className={s.list}>
            {circles.data.map((c) => (
              <li key={c.id}>
                <Card variant="surface" className={s.bookHead}>
                  <div className={s.grow}>
                    <div className={s.bookTitle}>{c.name}</div>
                    <div className={s.small}>{c.members.length} {c.members.length === 1 ? 'member' : 'members'}</div>
                  </div>
                  <Button size="sm" variant="tonal" loading={sharingCid === c.id} onClick={() => void doShareToCircle(c.id)}>
                    Share
                  </Button>
                </Card>
              </li>
            ))}
          </ul>
        </div>
      </Sheet>
    </div>
  );
}
