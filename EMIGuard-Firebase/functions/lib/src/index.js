"use strict";
var __createBinding = (this && this.__createBinding) || (Object.create ? (function(o, m, k, k2) {
    if (k2 === undefined) k2 = k;
    var desc = Object.getOwnPropertyDescriptor(m, k);
    if (!desc || ("get" in desc ? !m.__esModule : desc.writable || desc.configurable)) {
      desc = { enumerable: true, get: function() { return m[k]; } };
    }
    Object.defineProperty(o, k2, desc);
}) : (function(o, m, k, k2) {
    if (k2 === undefined) k2 = k;
    o[k2] = m[k];
}));
var __setModuleDefault = (this && this.__setModuleDefault) || (Object.create ? (function(o, v) {
    Object.defineProperty(o, "default", { enumerable: true, value: v });
}) : function(o, v) {
    o["default"] = v;
});
var __importStar = (this && this.__importStar) || (function () {
    var ownKeys = function(o) {
        ownKeys = Object.getOwnPropertyNames || function (o) {
            var ar = [];
            for (var k in o) if (Object.prototype.hasOwnProperty.call(o, k)) ar[ar.length] = k;
            return ar;
        };
        return ownKeys(o);
    };
    return function (mod) {
        if (mod && mod.__esModule) return mod;
        var result = {};
        if (mod != null) for (var k = ownKeys(mod), i = 0; i < k.length; i++) if (k[i] !== "default") __createBinding(result, mod, k[i]);
        __setModuleDefault(result, mod);
        return result;
    };
})();
Object.defineProperty(exports, "__esModule", { value: true });
exports.evaluateDeviceCompatibility = exports.upsertCompatibilityEntry = exports.generateFinancialDocument = exports.createOrResolveDispute = exports.reversePayment = exports.recordPayment = exports.redeemCustomerInvitation = exports.revokeCustomerInvitation = exports.createCustomerInvitation = exports.createSaleAtomic = exports.registerProductAndDevice = exports.createCustomer = exports.inviteOrUpdateStaff = exports.createOrganization = exports.previewEmiSchedule = void 0;
const admin = __importStar(require("firebase-admin"));
const https_1 = require("firebase-functions/v2/https");
const v2_1 = require("firebase-functions/v2");
const services_1 = require("./services");
const types_1 = require("./types");
const emiEngine_1 = require("./emiEngine");
admin.initializeApp();
// Cost-control: bounded default concurrency & region near Indian users (asia-south1)
(0, v2_1.setGlobalOptions)({
    region: 'asia-south1',
    maxInstances: 10,
    memory: '256MiB',
    timeoutSeconds: 30,
});
const firestoreDb = admin.firestore();
const storageBucket = admin.storage().bucket();
const adminStore = {
    nowIso: () => new Date().toISOString(),
    generateId: (prefix) => `${prefix}_${firestoreDb.collection('_ids').doc().id}`,
    async runTransaction(fn) {
        return firestoreDb.runTransaction(async (fTx) => {
            const ctx = {
                async get(path) {
                    const snap = await fTx.get(firestoreDb.doc(path));
                    return snap.exists ? snap.data() : null;
                },
                async list(collectionPath) {
                    const snap = await fTx.get(firestoreDb.collection(collectionPath).limit(200));
                    return snap.docs.map((d) => ({ id: d.id, data: d.data() }));
                },
                set(path, data) {
                    fTx.set(firestoreDb.doc(path), data);
                },
                update(path, partial) {
                    fTx.update(firestoreDb.doc(path), partial);
                },
                delete(path) {
                    fTx.delete(firestoreDb.doc(path));
                },
            };
            return fn(ctx);
        });
    },
};
const service = new services_1.EmiGuardBackendService(adminStore);
function toAuth(req) {
    if (!req.auth)
        return null;
    return {
        uid: req.auth.uid,
        emailVerified: Boolean(req.auth.token.email_verified),
        phoneNumber: typeof req.auth.token.phone_number === 'string' ? req.auth.token.phone_number : null,
    };
}
function handleError(err) {
    if (err instanceof types_1.DomainError) {
        throw new https_1.HttpsError(err.code, err.message);
    }
    throw new https_1.HttpsError('internal', 'Unexpected server error');
}
exports.previewEmiSchedule = (0, https_1.onCall)(async (req) => {
    try {
        return (0, emiEngine_1.calculateEmiSchedule)(req.data);
    }
    catch (err) {
        handleError(err);
    }
});
exports.createOrganization = (0, https_1.onCall)(async (req) => {
    try {
        return await service.createOrganization(toAuth(req), req.data);
    }
    catch (err) {
        handleError(err);
    }
});
exports.inviteOrUpdateStaff = (0, https_1.onCall)(async (req) => {
    try {
        return await service.inviteOrUpdateStaff(toAuth(req), req.data);
    }
    catch (err) {
        handleError(err);
    }
});
exports.createCustomer = (0, https_1.onCall)(async (req) => {
    try {
        return await service.createCustomer(toAuth(req), req.data);
    }
    catch (err) {
        handleError(err);
    }
});
exports.registerProductAndDevice = (0, https_1.onCall)(async (req) => {
    try {
        return await service.registerProductAndDevice(toAuth(req), req.data);
    }
    catch (err) {
        handleError(err);
    }
});
exports.createSaleAtomic = (0, https_1.onCall)(async (req) => {
    try {
        return await service.createSaleAtomic(toAuth(req), req.data);
    }
    catch (err) {
        handleError(err);
    }
});
exports.createCustomerInvitation = (0, https_1.onCall)(async (req) => {
    try {
        return await service.createCustomerInvitation(toAuth(req), req.data);
    }
    catch (err) {
        handleError(err);
    }
});
exports.revokeCustomerInvitation = (0, https_1.onCall)(async (req) => {
    try {
        await service.revokeCustomerInvitation(toAuth(req), req.data);
        return { ok: true };
    }
    catch (err) {
        handleError(err);
    }
});
exports.redeemCustomerInvitation = (0, https_1.onCall)(async (req) => {
    try {
        return await service.redeemCustomerInvitation(toAuth(req), req.data);
    }
    catch (err) {
        handleError(err);
    }
});
exports.recordPayment = (0, https_1.onCall)(async (req) => {
    try {
        return await service.recordPayment(toAuth(req), req.data);
    }
    catch (err) {
        handleError(err);
    }
});
exports.reversePayment = (0, https_1.onCall)(async (req) => {
    try {
        return await service.reversePayment(toAuth(req), req.data);
    }
    catch (err) {
        handleError(err);
    }
});
exports.createOrResolveDispute = (0, https_1.onCall)(async (req) => {
    try {
        return await service.createOrResolveDispute(toAuth(req), req.data);
    }
    catch (err) {
        handleError(err);
    }
});
exports.generateFinancialDocument = (0, https_1.onCall)(async (req) => {
    try {
        const result = await service.generateDocumentPdf(toAuth(req), req.data);
        const agreement = await firestoreDb
            .doc(`organizations/${req.data.organizationId}/agreements/${req.data.agreementId}`)
            .get();
        const customerId = agreement.get('customerId');
        const storagePath = `organizations/${req.data.organizationId}/customers/${customerId}/documents/${result.fileName}`;
        await storageBucket.file(storagePath).save(result.pdfBuffer, {
            contentType: 'application/pdf',
            resumable: false,
            metadata: {
                cacheControl: 'private, max-age=0, no-store',
            },
        });
        return {
            fileName: result.fileName,
            storagePath,
            sizeBytes: result.pdfBuffer.byteLength,
        };
    }
    catch (err) {
        handleError(err);
    }
});
exports.upsertCompatibilityEntry = (0, https_1.onCall)(async (req) => {
    try {
        return await service.upsertCompatibilityEntry(toAuth(req), req.data);
    }
    catch (err) {
        handleError(err);
    }
});
exports.evaluateDeviceCompatibility = (0, https_1.onCall)(async (req) => {
    try {
        return await service.evaluateDeviceCompatibility(toAuth(req), req.data);
    }
    catch (err) {
        handleError(err);
    }
});
//# sourceMappingURL=index.js.map