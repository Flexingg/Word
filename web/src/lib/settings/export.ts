/** "Export my data": reads every Word collection of the signed-in user and downloads one JSON file. */
import { getDocs } from 'firebase/firestore';
import { collectionRef, COLLECTION_NAMES, type CollectionName, type WordSettings } from '../../data';
import { getMeta } from '../content';
import { buildExport, exportFilename, exportReplacer } from './model';

export const APP_VERSION = '0.1.0';

export async function exportMyData(user: { uid: string; email: string | null }, settings: WordSettings): Promise<{ filename: string; counts: Record<string, number> }> {
  const collections: Partial<Record<CollectionName, Record<string, unknown>[]>> = {};
  await Promise.all(
    COLLECTION_NAMES.map(async (name) => {
      const snap = await getDocs(collectionRef(user.uid, name));
      collections[name] = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
    }),
  );
  const contentVersion = await getMeta().then((m) => m.version).catch(() => undefined);
  const now = new Date();
  const doc = buildExport({ now, uid: user.uid, email: user.email, ...(contentVersion ? { contentVersion } : {}), appVersion: APP_VERSION, settings, collections });
  const blob = new Blob([JSON.stringify(doc, exportReplacer, 2)], { type: 'application/json' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = exportFilename(now);
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
  const counts = Object.fromEntries(Object.entries((doc.collections as Record<string, unknown[]>)).map(([k, v]) => [k, v.length]));
  return { filename: exportFilename(now), counts };
}
