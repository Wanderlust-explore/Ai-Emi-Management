import { DataStore, DocData, TxContext } from './services';

/**
 * Isolated transactional in-memory DataStore used ONLY by automated Node tests.
 * Uses copy-on-write staging so thrown errors cleanly roll back partial mutations,
 * matching Firestore transaction atomicity semantics.
 *
 * Also enforces a configurable `maxListLimit` (default 200) matching the Firestore
 * adapter cap so regression tests verify no financial path depends on unbounded tx.list scans.
 */
export class InMemoryTransactionalStore implements DataStore {
  private readonly docs = new Map<string, DocData>();
  private counter = 0;
  private fixedIso: string;
  private readonly maxListLimit: number;
  private txChain: Promise<unknown> = Promise.resolve();

  constructor(initialIso = '2027-01-10T10:00:00.000Z', maxListLimit = 200) {
    this.fixedIso = initialIso;
    this.maxListLimit = maxListLimit;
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
    const execute = async (): Promise<T> => {
      const staged = new Map<string, DocData | null>();
      const outer = this;
      let hasWritten = false;

      function assertReadBeforeWrite(op: string, targetPath: string): void {
        if (hasWritten) {
          throw new Error(
            `Firestore transaction violation: ${op}("${targetPath}") called after a write inside runTransaction. All reads must occur before any write.`
          );
        }
      }

      const tx: TxContext = {
        async get(path: string): Promise<DocData | null> {
          assertReadBeforeWrite('get', path);
          return outer.snapshotDoc(path);
        },
        async list(collectionPath: string): Promise<Array<{ id: string; data: DocData }>> {
          assertReadBeforeWrite('list', collectionPath);
          // Simulates Firestore adapter bounded list cap (default 200)
          return outer.listDocs(collectionPath).slice(0, outer.maxListLimit);
        },
        async queryByField(
          collectionPath: string,
          field: string,
          value: string | number | boolean,
          limitCount = 100
        ): Promise<Array<{ id: string; data: DocData }>> {
          assertReadBeforeWrite('queryByField', `${collectionPath}?${field}=${String(value)}`);
          return outer
            .listDocs(collectionPath)
            .filter((item) => item.data[field] === value)
            .slice(0, limitCount);
        },
        set(path: string, data: DocData): void {
          hasWritten = true;
          staged.set(path, structuredClone(data));
        },
        update(path: string, partial: DocData): void {
          hasWritten = true;
          const current = staged.has(path) ? staged.get(path) : outer.docs.get(path);
          if (!current) {
            throw new Error(`Cannot update missing document: ${path}`);
          }
          staged.set(path, { ...structuredClone(current), ...structuredClone(partial) });
        },
        delete(path: string): void {
          hasWritten = true;
          staged.set(path, null);
        },
      };

      const output = await fn(tx);
      // Commit staged writes only after fn succeeds
      for (const [key, val] of staged.entries()) {
        if (val === null) this.docs.delete(key);
        else this.docs.set(key, val);
      }
      return output;
    };

    const next = this.txChain.then(execute, execute);
    this.txChain = next.then(() => undefined, () => undefined);
    return next;
  }
}
