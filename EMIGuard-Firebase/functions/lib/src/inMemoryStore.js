"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.InMemoryTransactionalStore = void 0;
/**
 * Isolated transactional in-memory DataStore used ONLY by automated Node tests.
 * Uses copy-on-write staging so thrown errors cleanly roll back partial mutations,
 * matching Firestore transaction atomicity semantics.
 */
class InMemoryTransactionalStore {
    docs = new Map();
    counter = 0;
    fixedIso;
    constructor(initialIso = '2027-01-10T10:00:00.000Z') {
        this.fixedIso = initialIso;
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
        const tx = {
            async get(path) {
                if (staged.has(path)) {
                    const v = staged.get(path);
                    return v ? structuredClone(v) : null;
                }
                return outer.snapshotDoc(path);
            },
            async list(collectionPath) {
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
        const outer = this;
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