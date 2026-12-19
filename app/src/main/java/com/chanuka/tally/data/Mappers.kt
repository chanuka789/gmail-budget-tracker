package com.chanuka.tally.data

import com.chanuka.tally.data.db.AccountEntity
import com.chanuka.tally.data.db.DepositEntity
import com.chanuka.tally.data.db.IncomeEntity
import com.chanuka.tally.data.db.PurchaseEntity
import com.chanuka.tally.data.db.SubscriptionEntity
import com.chanuka.tally.domain.Account
import com.chanuka.tally.domain.AccountKind
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Deposit
import com.chanuka.tally.domain.Income
import com.chanuka.tally.domain.InterestType
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.Source
import com.chanuka.tally.domain.Subscription
import com.chanuka.tally.domain.SubscriptionFinder
import java.time.LocalDate
import java.time.LocalTime

fun category(name: String) = Category.valueOf(name)

fun PurchaseEntity.toDomain() = Purchase(
    id = id,
    merchant = merchant,
    category = category(category),
    amount = amountQar,
    date = LocalDate.ofEpochDay(epochDay),
    time = LocalTime.of((minuteOfDay / 60).coerceIn(0, 23), minuteOfDay % 60),
    sources = sources.split(",").mapNotNull { s -> Source.entries.firstOrNull { it.name == s.trim() } },
    sender = sender,
    summary = summary,
    cardLast4 = cardLast4,
    originalAmount = amount,
    currency = currency,
    isWithdrawal = isWithdrawal,
    accountId = accountId,
    domain = domain,
    needsCheck = needsCheck,
    note = note,
    gmailId = sourceKey.removePrefix("gmail:").takeIf { sourceKey.startsWith("gmail:") },
    splitFrom = if (sourceKey.startsWith("split:")) sourceKey.split(":").getOrNull(1)?.toLongOrNull() else null,
    kind = com.chanuka.tally.domain.MoveKind.of(kind),
    company = company,
    transferId = transferId,
    incomeId = incomeId,
    fromAddress = fromAddress,
    balanceAfter = balanceAfter,
    checkReason = checkReason,
    smsEvidence = smsEvidence,
)

fun AccountEntity.toDomain() = Account(
    id, name, if (kind == "Cash") AccountKind.Cash else AccountKind.Bank, currency, openingBalance,
    LocalDate.ofEpochDay(openingEpochDay), cardLast4, company, primaryAccount,
)
fun Account.toEntity() = AccountEntity(id, name, kind.name, currency, openingBalance, openingDate.toEpochDay(), cardLast4, company, primary)

fun DepositEntity.toDomain() = Deposit(
    id, bank, currency, principal, ratePercent, LocalDate.ofEpochDay(startEpochDay), LocalDate.ofEpochDay(maturityEpochDay),
    InterestType.entries.firstOrNull { it.name == interestType } ?: InterestType.AtMaturity,
    fromAccountId,
)
fun Deposit.toEntity() = DepositEntity(id, bank, currency, principal, ratePercent, start.toEpochDay(), maturity.toEpochDay(), interestType.name, fromAccountId)

fun IncomeEntity.toDomain() = Income(id, name, amount, currency, payDay, accountId, LocalDate.ofEpochDay(startEpochDay), repeatsMonthly, company)
fun Income.toEntity() = IncomeEntity(id, name, amount, currency, payDay, accountId, start.toEpochDay(), repeatsMonthly, company)

fun com.chanuka.tally.data.db.BillEntity.toDomain() = com.chanuka.tally.domain.Bill(id, name, amount, currency, LocalDate.ofEpochDay(dueEpochDay), repeat, remindDaysBefore, company)
fun com.chanuka.tally.domain.Bill.toEntity() = com.chanuka.tally.data.db.BillEntity(id, name, amount, currency, due.toEpochDay(), repeat, remindDaysBefore, company)

fun SubscriptionEntity.toDomain(rates: Map<String, Double>) = Subscription(
    name = name,
    category = category(category),
    monthlyAmount = SubscriptionFinder.monthlyCost(com.chanuka.tally.domain.Currency.toQar(amount, currency, rates), cycle),
    nextRenewal = LocalDate.ofEpochDay(nextRenewalEpochDay),
    cycle = cycle,
    id = id,
    domain = domain,
    amount = amount,
    currency = currency,
    active = active,
    autoDetected = autoDetected,
    company = company,
)
fun Subscription.toEntity() = SubscriptionEntity(id, name, domain, category.name, amount, currency, cycle, nextRenewal.toEpochDay(), active, autoDetected, company)
