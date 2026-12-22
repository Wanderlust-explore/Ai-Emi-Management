"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.InMemoryTransactionalStore = void 0;
/**
 * Isolated transactional in-memory DataStore used ONLY by automated Node tests.
 * Uses copy-on-write staging so thrown errors cleanly roll back partial mutations,
 * matching Firestore transaction atomicity semantics.
 *
 * Also enforces a configurable `maxListLimit` (default 200) matching the Firestore
 * adapter cap so regression tests verify no financial path depends on unbounded tx.list scans.
 */
class InMemoryTransactionalStore {
    docs = new Map();
    counter = 0;
    fixedIso;
    maxListLimit;
    constructor(initialIso = '2027-01-10T10:00:00.000Z', maxListLimit = 200) {
        this.fixedIso = initialIso;
        this.maxListLimit = maxListLimit;
    }
    setClock(iso) {
        this.fixedIso = iso;
    }
    nowIso() {
        return this.fixedIso;
    }
    generateId(prefix) {
        this.counter += 1;
        return `${prefix}_${String(this.counter).padStart(4, '0')}`;
    }
    snapshotDoc(path) {
        const val = this.docs.get(path);
        return val ? structuredClone(val) : null;
    }
    listDocs(collectionPath) {
        const prefix = collectionPath.endsWith('/') ? collectionPath : `${collectionPath}/`;
        const result = [];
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
    async runTransaction(fn) {
        const staged = new Map();
        const outer = this;
        function mergeCollection(collectionPath) {
            const merged = new Map();
            for (const item of outer.listDocs(collectionPath)) {
                merged.set(item.id, item.data);
            }
            const prefix = collectionPath.endsWith('/') ? collectionPath : `${collectionPath}/`;
            for (const [key, val] of staged.entries()) {
                if (key.startsWith(prefix)) {
                    const remainder = key.slice(prefix.length);
                    if (!remainder.includes('/')) {
                        if (val === null)
                            merged.delete(remainder);
                        else
                            merged.set(remainder, structuredClone(val));
                    }
                }
            }
            return Array.from(merged.entries()).map(([id, data]) => ({ id, data }));
        }
        const tx = {
            async get(path) {
                if (staged.has(path)) {
                    const v = staged.get(path);
                    return v ? structuredClone(v) : null;
                }
                return outer.snapshotDoc(path);
            },
            async list(collectionPath) {
                // Simulates Firestore adapter bounded list cap (default 200)
                return mergeCollection(collectionPath).slice(0, outer.maxListLimit);
            },
            async queryByField(collectionPath, field, value, limitCount = 100) {
                return mergeCollection(collectionPath)
                    .filter((item) => item.data[field] === value)
                    .slice(0, limitCount);
            },
            set(path, data) {
                staged.set(path, structuredClone(data));
            },
            update(path, partial) {
                const current = staged.has(path) ? staged.get(path) : outer.docs.get(path);
                if (!current) {
                    throw new Error(`Cannot update missing document: ${path}`);
                }
                staged.set(path, { ...structuredClone(current), ...structuredClone(partial) });
            },
            delete(path) {
                staged.set(path, null);
            },
        };
        const output = await fn(tx);
        // Commit staged writes only after fn succeeds
        for (const [key, val] of staged.entries()) {
            if (val === null)
                this.docs.delete(key);
            else
                this.docs.set(key, val);
        }
        return output;
    }
}
exports.InMemoryTransactionalStore = InMemoryTransactionalStore;
//# sourceMappingURL=inMemoryStore.js.map