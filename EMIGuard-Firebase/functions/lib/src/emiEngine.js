"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.roundDivHalfUp = roundDivHalfUp;
exports.roundToNearestRupee = roundToNearestRupee;
exports.addMonthsIso = addMonthsIso;
exports.calculateEmiSchedule = calculateEmiSchedule;
exports.allocatePaymentOldestFirst = allocatePaymentOldestFirst;
const types_1 = require("./types");
/**
 * Exact BigInt / scaled-integer rounding helpers to eliminate floating-point drift.
 * All monetary inputs and outputs are integer paise (1 INR = 100 paise).
 * Interest rates are expressed in basis points (12.00% = 1200 bps, 10.50% = 1050 bps).
 */
function roundDivHalfUp(numerator, denominator) {
    if (denominator <= 0n) {
        throw new types_1.DomainError('invalid-argument', 'Denominator must be positive');
    }
    const negative = numerator < 0n;
    const absNum = negative ? -numerator : numerator;
    const q = (absNum * 2n + denominator) / (denominator * 2n);
    return negative ? -q : q;
}
function roundToNearestRupee(paise) {
    return roundDivHalfUp(paise, 100n) * 100n;
}
function assertSafeInteger(value, label) {
    if (!Number.isInteger(value) || !Number.isSafeInteger(value)) {
        throw new types_1.DomainError('invalid-argument', `${label} must be a safe integer`);
    }
}
function addMonthsIso(isoDate, monthsToAdd) {
    const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(isoDate);
    if (!match) {
        throw new types_1.DomainError('invalid-argument', `Invalid ISO date format: ${isoDate}`);
    }
    const year = Number(match[1]);
    const month = Number(match[2]) - 1;
    const day = Number(match[3]);
    const targetMonthIndex = month + monthsToAdd;
    const targetYear = year + Math.floor(targetMonthIndex / 12);
    const normalizedMonth = ((targetMonthIndex % 12) + 12) % 12;
    const daysInTargetMonth = new Date(Date.UTC(targetYear, normalizedMonth + 1, 0)).getUTCDate();
    const clampedDay = Math.min(day, daysInTargetMonth);
    const mm = String(normalizedMonth + 1).padStart(2, '0');
    const dd = String(clampedDay).padStart(2, '0');
    return `${targetYear}-${mm}-${dd}`;
}
/**
 * High-precision pow for decimal monthly rate r = annualRateBps / (12 * 10000)
 * using BigInt fixed-point scale 10^18 so Kotlin BigDecimal and TS BigInt match exactly.
 */
const SCALE = 1000000000000000000n; // 1e18
function powScaled(baseScaled, exponent) {
    let result = SCALE;
    let base = baseScaled;
    let exp = exponent;
    while (exp > 0) {
        if (exp % 2 === 1) {
            result = roundDivHalfUp(result * base, SCALE);
        }
        exp = Math.floor(exp / 2);
        if (exp > 0) {
            base = roundDivHalfUp(base * base, SCALE);
        }
    }
    return result;
}
function calculateEmiSchedule(input) {
    assertSafeInteger(input.productPricePaise, 'productPricePaise');
    assertSafeInteger(input.downPaymentPaise, 'downPaymentPaise');
    assertSafeInteger(input.annualRateBps, 'annualRateBps');
    assertSafeInteger(input.tenureMonths, 'tenureMonths');
    assertSafeInteger(input.processingFeePaise, 'processingFeePaise');
    if (input.productPricePaise <= 0) {
        throw new types_1.DomainError('invalid-argument', 'Product price must be greater than zero');
    }
    if (input.downPaymentPaise < 0 || input.downPaymentPaise >= input.productPricePaise) {
        throw new types_1.DomainError('invalid-argument', 'Down payment must be >= 0 and strictly less than product price');
    }
    if (input.annualRateBps < 0 || input.annualRateBps > 6000) {
        throw new types_1.DomainError('invalid-argument', 'Annual interest rate must be between 0% and 60%');
    }
    if (input.tenureMonths < 1 || input.tenureMonths > 60) {
        throw new types_1.DomainError('invalid-argument', 'Tenure must be between 1 and 60 months');
    }
    if (input.processingFeePaise < 0) {
        throw new types_1.DomainError('invalid-argument', 'Processing fee cannot be negative');
    }
    const principal = BigInt(input.productPricePaise - input.downPaymentPaise);
    const tenure = BigInt(input.tenureMonths);
    const rateBps = BigInt(input.annualRateBps);
    const roundToRupee = input.roundToRupee ?? true;
    const effectiveMethod = input.annualRateBps === 0 ? 'ZERO_INTEREST' : input.method;
    const installments = [];
    let totalInterest = 0n;
    let totalRepayment = 0n;
    if (effectiveMethod === 'ZERO_INTEREST' || effectiveMethod === 'FLAT_RATE') {
        totalInterest =
            effectiveMethod === 'ZERO_INTEREST'
                ? 0n
                : roundDivHalfUp(principal * rateBps * tenure, 12n * 10000n);
        totalRepayment = principal + totalInterest;
        const rawRegular = roundDivHalfUp(totalRepayment, tenure);
        const regularEmi = roundToRupee ? roundToNearestRupee(rawRegular) : rawRegular;
        const regularPrincipal = roundDivHalfUp(principal, tenure);
        let paidRepaymentSoFar = 0n;
        let paidPrincipalSoFar = 0n;
        let paidInterestSoFar = 0n;
        for (let i = 1; i <= input.tenureMonths; i++) {
            const isLast = i === input.tenureMonths;
            const amountDue = isLast ? totalRepayment - paidRepaymentSoFar : regularEmi;
            const principalPart = isLast ? principal - paidPrincipalSoFar : regularPrincipal;
            const interestPart = isLast
                ? totalInterest - paidInterestSoFar
                : amountDue - principalPart;
            paidRepaymentSoFar += amountDue;
            paidPrincipalSoFar += principalPart;
            paidInterestSoFar += interestPart;
            const remainingPrincipal = principal - paidPrincipalSoFar;
            installments.push({
                installmentNumber: i,
                dueDate: addMonthsIso(input.firstDueDate, i - 1),
                amountDuePaise: Number(amountDue),
                principalComponentPaise: Number(principalPart),
                interestComponentPaise: Number(interestPart),
                remainingPrincipalAfterPaise: Number(remainingPrincipal < 0n ? 0n : remainingPrincipal),
            });
        }
    }
    else {
        // Reducing-balance standard EMI: P * r * (1+r)^n / ((1+r)^n - 1)
        const monthlyRateScaled = roundDivHalfUp(rateBps * SCALE, 12n * 10000n);
        const onePlusR = SCALE + monthlyRateScaled;
        const factor = powScaled(onePlusR, input.tenureMonths);
        const emiNumerator = principal * monthlyRateScaled * factor;
        const emiDenominator = (factor - SCALE) * SCALE;
        const rawEmi = roundDivHalfUp(emiNumerator, emiDenominator);
        const regularEmi = roundToRupee ? roundToNearestRupee(rawEmi) : rawEmi;
        let remainingPrincipal = principal;
        for (let i = 1; i <= input.tenureMonths; i++) {
            const isLast = i === input.tenureMonths;
            const interestPart = roundDivHalfUp(remainingPrincipal * rateBps, 12n * 10000n);
            let principalPart;
            let amountDue;
            if (isLast) {
                principalPart = remainingPrincipal;
                amountDue = principalPart + interestPart;
            }
            else {
                principalPart = regularEmi - interestPart;
                if (principalPart > remainingPrincipal) {
                    principalPart = remainingPrincipal;
                }
                amountDue = principalPart + interestPart;
            }
            remainingPrincipal -= principalPart;
            totalInterest += interestPart;
            totalRepayment += amountDue;
            installments.push({
                installmentNumber: i,
                dueDate: addMonthsIso(input.firstDueDate, i - 1),
                amountDuePaise: Number(amountDue),
                principalComponentPaise: Number(principalPart),
                interestComponentPaise: Number(interestPart),
                remainingPrincipalAfterPaise: Number(remainingPrincipal),
            });
        }
    }
    // Final strict invariant verification
    const sumAmount = installments.reduce((acc, item) => acc + item.amountDuePaise, 0);
    const sumPrincipal = installments.reduce((acc, item) => acc + item.principalComponentPaise, 0);
    if (sumAmount !== Number(totalRepayment) || sumPrincipal !== Number(principal)) {
        throw new types_1.DomainError('failed-precondition', 'EMI schedule invariant check failed');
    }
    return {
        principalPaise: Number(principal),
        downPaymentPaise: input.downPaymentPaise,
        processingFeePaise: input.processingFeePaise,
        totalInterestPaise: Number(totalInterest),
        totalRepaymentPaise: Number(totalRepayment),
        totalCostOfPurchasePaise: input.downPaymentPaise + Number(totalRepayment) + input.processingFeePaise,
        regularInstallmentPaise: installments[0].amountDuePaise,
        finalInstallmentPaise: installments[installments.length - 1].amountDuePaise,
        method: effectiveMethod,
        annualRateBps: input.annualRateBps,
        tenureMonths: input.tenureMonths,
        installments,
    };
}
/**
 * Allocates a verified payment across installments oldest-first (overdue/pending/partial).
 * Supports partial payments, full payments, and advance payments.
 * Rejects overpayments exceeding total outstanding balance so funds are never silently lost.
 */
function allocatePaymentOldestFirst(installments, paymentAmountPaise, asOfIsoDate) {
    assertSafeInteger(paymentAmountPaise, 'paymentAmountPaise');
    if (paymentAmountPaise <= 0) {
        throw new types_1.DomainError('invalid-argument', 'Payment amount must be greater than zero');
    }
    const ordered = [...installments].sort((a, b) => a.installmentNumber - b.installmentNumber);
    const totalOutstanding = ordered.reduce((sum, inst) => sum + (inst.amountDuePaise - inst.amountPaidPaise), 0);
    if (paymentAmountPaise > totalOutstanding) {
        throw new types_1.DomainError('failed-precondition', `Payment (${paymentAmountPaise} paise) exceeds outstanding balance (${totalOutstanding} paise)`);
    }
    let remaining = paymentAmountPaise;
    const allocations = [];
    for (const inst of ordered) {
        if (remaining <= 0)
            break;
        const dueLeft = inst.amountDuePaise - inst.amountPaidPaise;
        if (dueLeft <= 0)
            continue;
        const allocate = Math.min(remaining, dueLeft);
        const newPaid = inst.amountPaidPaise + allocate;
        let newStatus;
        if (newPaid >= inst.amountDuePaise) {
            newStatus = 'PAID';
        }
        else if (newPaid > 0) {
            newStatus = inst.dueDate < asOfIsoDate ? 'OVERDUE' : 'PARTIAL';
        }
        else {
            newStatus = inst.dueDate < asOfIsoDate ? 'OVERDUE' : 'PENDING';
        }
        allocations.push({
            installmentId: inst.installmentId,
            installmentNumber: inst.installmentNumber,
            allocatedPaise: allocate,
            newAmountPaidPaise: newPaid,
            newStatus,
        });
        remaining -= allocate;
    }
    return { allocations, remainingUnallocatedPaise: remaining };
}
//# sourceMappingURL=emiEngine.js.map