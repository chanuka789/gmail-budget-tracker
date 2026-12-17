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

fun category(name: String) = Category.entries.firstOrNull { it.name == name } ?: Category.Other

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
)

fun AccountEntity.toDomain() = Account(
    id, name, if (kind == "Cash") AccountKind.Cash else AccountKind.Bank, currency, openingBalance,
    LocalDate.ofEpochDay(openingEpochDay), cardLast4,
)
fun Account.toEntity() = AccountEntity(id, name, kind.name, currency, openingBalance, openingDate.toEpochDay(), cardLast4)

fun DepositEntity.toDomain() = Deposit(
    id, bank, currency, principal, ratePercent, LocalDate.ofEpochDay(startEpochDay), LocalDate.ofEpochDay(maturityEpochDay),
    InterestType.entries.firstOrNull { it.name == interestType } ?: InterestType.AtMaturity,
)
fun Deposit.toEntity() = DepositEntity(id, bank, currency, principal, ratePercent, start.toEpochDay(), maturity.toEpochDay(), interestType.name)

fun IncomeEntity.toDomain() = Income(id, name, amount, currency, payDay, accountId, LocalDate.ofEpochDay(startEpochDay), repeatsMonthly)
fun Income.toEntity() = IncomeEntity(id, name, amount, currency, payDay, accountId, start.toEpochDay(), repeatsMonthly)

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
)
fun Subscription.toEntity() = SubscriptionEntity(id, name, domain, category.name, amount, currency, cycle, nextRenewal.toEpochDay(), active, autoDetected)
