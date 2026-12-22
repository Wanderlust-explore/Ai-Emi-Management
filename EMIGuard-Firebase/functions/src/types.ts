export type StaffRole =
  | 'PLATFORM_ADMIN'
  | 'OWNER'
  | 'BRANCH_MANAGER'
  | 'SALES_EXECUTIVE'
  | 'COLLECTION_EXECUTIVE'
  | 'ACCOUNTANT'
  | 'AUDITOR';

export type InterestMethod = 'FLAT_RATE' | 'REDUCING_BALANCE' | 'ZERO_INTEREST';

export type AgreementStatus =
  | 'DRAFT'
  | 'PENDING_ACCEPTANCE'
  | 'ACTIVE'
  | 'OVERDUE'
  | 'DISPUTED'
  | 'COMPLETED'
  | 'CANCELLED';

export type InstallmentStatus = 'PENDING' | 'PARTIAL' | 'PAID' | 'OVERDUE';

export type PaymentMethod = 'CASH' | 'UPI_VERIFIED' | 'BANK_TRANSFER';

export type PaymentStatus =
  | 'VERIFIED'
  | 'PENDING_VERIFICATION'
  | 'FAILED'
  | 'REVERSED';

export type DeviceStatus = 'AVAILABLE' | 'RESERVED' | 'SOLD' | 'RETURNED';

export interface EmiCalculationInput {
  productPricePaise: number;
  downPaymentPaise: number;
  annualRateBps: number; // e.g., 12% = 1200, 10.5% = 1050
  tenureMonths: number;
  processingFeePaise: number;
  method: InterestMethod;
  firstDueDate: string; // YYYY-MM-DD
  roundToRupee?: boolean;
}

export interface InstallmentScheduleItem {
  installmentNumber: number;
  dueDate: string;
  amountDuePaise: number;
  principalComponentPaise: number;
  interestComponentPaise: number;
  remainingPrincipalAfterPaise: number;
}

export interface EmiScheduleResult {
  principalPaise: number;
  downPaymentPaise: number;
  processingFeePaise: number;
  totalInterestPaise: number;
  totalRepaymentPaise: number;
  totalCostOfPurchasePaise: number;
  regularInstallmentPaise: number;
  finalInstallmentPaise: number;
  method: InterestMethod;
  annualRateBps: number;
  tenureMonths: number;
  installments: InstallmentScheduleItem[];
}

export interface StoredInstallment extends InstallmentScheduleItem {
  installmentId: string;
  organizationId: string;
  agreementId: string;
  linkedUserId: string | null;
  amountPaidPaise: number;
  status: InstallmentStatus;
  paidAt: string | null;
}

export interface PaymentAllocationResult {
  installmentId: string;
  installmentNumber: number;
  allocatedPaise: number;
  newAmountPaidPaise: number;
  newStatus: InstallmentStatus;
}

export interface ProviderStatusRecord {
  recordId: string;
  organizationId: string;
  agreementId: string;
  deviceId: string;
  linkedUserId: string | null;
  providerId: string;
  mode: 'SIMULATED_ONLY';
  realRestrictionsEnabled: false;
  consentCaptured: boolean;
  enrollmentStatus:
    | 'NOT_ENROLLED'
    | 'CONSENT_PENDING'
    | 'SIMULATED_ENROLLED'
    | 'DISPUTE_PAUSED'
    | 'RELEASED';
  deviceStatusLabel: string;
  lastSyncedAt: string;
  note: string;
}

export interface AuthContext {
  uid: string;
  emailVerified: boolean;
  phoneNumber: string | null;
  email?: string | null;
  displayName?: string | null;
}

export class DomainError extends Error {
  constructor(
    public readonly code:
      | 'unauthenticated'
      | 'permission-denied'
      | 'invalid-argument'
      | 'not-found'
      | 'already-exists'
      | 'failed-precondition'
      | 'resource-exhausted',
    message: string
  ) {
    super(message);
    this.name = 'DomainError';
  }
}
