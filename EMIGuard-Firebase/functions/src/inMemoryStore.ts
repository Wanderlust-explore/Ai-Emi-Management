import { DataStore, DocData, TxContext } from './services';

/**
 * Isolated transactional in-memory DataStore used ONLY by automated Node tests.
 * Uses copy-on-write staging so thrown errors cleanly roll back partial mutations,
 * matching Firestore transaction atomicity semantics.
 */
export class InMemoryTransactionalStore implements DataStore {
  private readonly docs = new Map<string, DocData>();
  private counter = 0;
  private fixedIso: string;

  constructor(initialIso = '2027-01-10T10:00:00.000Z') {
    this.fixedIso = initialIso;
  }

  setClock(iso: string): void {
    this.fixedIso = iso;
  }

  nowIso(): string {
    return this.fixedIso;
  }

  generateId(prefix: string): string {
    this.counter += 1;
    return `${prefix}_${String(this.counter).padStart(4, '0')}`;
  }

  snapshotDoc(path: string): DocData | null {
    const val = this.docs.get(path);
    return val ? structuredClone(val) : null;
  }

  listDocs(collectionPath: string): Array<{ id: string; data: DocData }> {
    const prefix = collectionPath.endsWith('/') ? collectionPath : `${collectionPath}/`;
    const result: Array<{ id: string; data: DocData }> = [];
    for (const [key, val] of this.docs.entries()) {
      if (key.startsWith(prefix)) {
        const remainder = key.slice(prefix.length);
        if (!remainder.includes('/')) {
          result.push({ id: remainder, data: structuredClone(val) });
        }
      }
    }
    return result;
  }

  async runTransaction<T>(fn: (tx: TxContext) => Promise<T>): Promise<T> {
    const staged = new Map<string, DocData | null>();

    const tx: TxContext = {
      async get(path: string): Promise<DocData | null> {
        if (staged.has(path)) {
          const v = staged.get(path);
          return v ? structuredClone(v) : null;
        }
        return outer.snapshotDoc(path);
      },
      async list(collectionPath: string): Promise<Array<{ id: string; data: DocData }>> {
        const merged = new Map<string, DocData>();
        for (const item of outer.listDocs(collectionPath)) {
          merged.set(item.id, item.data);
        }
        const prefix = collectionPath.endsWith('/') ? collectionPath : `${collectionPath}/`;
        for (const [key, val] of staged.entries()) {
          if (key.startsWith(prefix)) {
            const remainder = key.slice(prefix.length);
            if (!remainder.includes('/')) {
              if (val === null) merged.delete(remainder);
              else merged.set(remainder, structuredClone(val));
            }
          }
        }
        return Array.from(merged.entries()).map(([id, data]) => ({ id, data }));
      },
      set(path: string, data: DocData): void {
        staged.set(path, structuredClone(data));
      },
      update(path: string, partial: DocData): void {
        const current = staged.has(path) ? staged.get(path) : outer.docs.get(path);
        if (!current) {
          throw new Error(`Cannot update missing document: ${path}`);
        }
        staged.set(path, { ...structuredClone(current), ...structuredClone(partial) });
      },
      delete(path: string): void {
        staged.set(path, null);
      },
    };

    const outer = this;
    const output = await fn(tx);
    // Commit staged writes only after fn succeeds
    for (const [key, val] of staged.entries()) {
      if (val === null) this.docs.delete(key);
      else this.docs.set(key, val);
    }
    return output;
  }
}
