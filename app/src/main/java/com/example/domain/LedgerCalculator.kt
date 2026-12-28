package com.example.domain

import com.example.data.model.LedgerCategory
import com.example.data.model.LedgerCategoryOption
import com.example.data.model.LedgerDirection
import com.example.data.model.LedgerEntry
import com.example.data.model.LedgerEntryType
import com.example.data.model.LedgerRelationship
import com.example.data.model.PredefinedLedgerCategory
import java.math.BigDecimal
import java.math.RoundingMode
import java.security.SecureRandom
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

/**
 * Pure financial calculation and identity-normalization utilities for the Shared Ledger.
 * All monetary math is performed exclusively in exact integer paise (Long) — never Double or formatted text.
 */
object LedgerCalculator {
  const val MAX_AMOUNT_PAISE: Long = 100_000_000_000L // ₹100 crore
  const val MIN_AMOUNT_PAISE: Long = 1L // ₹0.01
  /** Reversed entries and their paired reversal entries stay visible in the Transactions UI for 1 week (7 days). */
  const val REVERSED_ENTRY_VISIBILITY_MS: Long = 7L * 24L * 60L * 60L * 1000L
  private const val INVITE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
  private const val INVITE_LENGTH = 10
  private val secureRandom = SecureRandom()

  enum class BalanceDirection {
    RECEIVABLE,
    PAYABLE,
    SETTLED,
  }

  data class BalanceSummary(
    /** Total outstanding money the other party owes the viewer. */
    val receivablePaise: Long,
    /** Total outstanding money the viewer owes the other party. */
    val payablePaise: Long,
    /** Signed difference: receivablePaise - payablePaise. */
    val netPaise: Long,
    val direction: BalanceDirection,
    /** Display name of the counterparty from the viewer's perspective. */
    val counterpartyName: String,
    /** Plain-English summary, e.g. "Rahul owes you ₹7,000". */
    val netHeadline: String,
  )

  data class Totals(
    val totalGivenPaise: Long,
    val totalReceivedPaise: Long,
    val netPaise: Long,
    val entryCount: Long,
  )

  data class EntryDisplay(
    val entry: LedgerEntry,
    /** Direction as experienced by the viewer (flipped for recipient). */
    val viewerDirection: LedgerDirection,
    val headline: String,
    val isReversed: Boolean,
    val isReversal: Boolean,
  )

  /**
   * Net Company Ledger settlement to fold into an employee's monthly salary slip.
   * Signed from the employee's pay perspective:
   * - Positive (> 0): company owes employee money -> added to salary (+₹600)
   * - Negative (< 0): employee owes company money -> deducted from salary (−₹600)
   * Allocations map ledgerRelationshipId -> signed paise to settle when payroll is marked Paid.
   */
  data class CompanyPayrollSettlement(
    val netSettlementPaise: Long,
    val allocations: Map<String, Long>,
  )

  /**
   * Computes exact running totals from a list of ledger entries (creator viewpoint).
   * Original entries that have been reversed are offset cleanly by their paired reversal,
   * so an accidental ₹5,000 entry brings receivable back to ₹0 instead of inflating both sides.
   */
  fun calculateTotalsFromEntries(entries: List<LedgerEntry>): Totals {
    var totalGiven = 0L
    var totalReceived = 0L
    val entryById = entries.associateBy { it.id }

    for (entry in entries) {
      if (entry.entryType == LedgerEntryType.ENTRY.name) {
        if (entry.direction == LedgerDirection.GIVEN.name) {
          totalGiven += entry.amountPaise
        } else if (entry.direction == LedgerDirection.RECEIVED.name) {
          totalReceived += entry.amountPaise
        }
      } else if (entry.entryType == LedgerEntryType.REVERSAL.name) {
        val original = entry.reversesEntryId?.let { entryById[it] }
        val originalDirection = original?.direction ?: oppositeDirection(entry.direction)
        if (originalDirection == LedgerDirection.GIVEN.name) {
          totalGiven -= entry.amountPaise
        } else if (originalDirection == LedgerDirection.RECEIVED.name) {
          totalReceived -= entry.amountPaise
        }
      }
    }
    val safeGiven = totalGiven.coerceAtLeast(0L)
    val safeReceived = totalReceived.coerceAtLeast(0L)
    return Totals(
      totalGivenPaise = safeGiven,
      totalReceivedPaise = safeReceived,
      netPaise = safeGiven - safeReceived,
      entryCount = entries.size.toLong(),
    )
  }

  /**
   * Filters ledger entries for UI display in the Transactions list.
   * Reversed original entries and their paired REVERSAL entries stay visible for 1 week (7 days)
   * after reversal, then are hidden from the transaction list. Stored records and balances are
   * never deleted or modified.
   */
  fun visibleEntries(
    entries: List<LedgerEntry>,
    nowMs: Long = System.currentTimeMillis(),
    retentionMs: Long = REVERSED_ENTRY_VISIBILITY_MS,
  ): List<LedgerEntry> {
    val entryById = entries.associateBy { it.id }
    return entries.filter { entry ->
      val reversalTimeMs = reversalTimestampMs(entry, entryById)
      reversalTimeMs == null || (nowMs - reversalTimeMs) < retentionMs
    }
  }

  /**
   * Returns the earliest epoch millis when a currently visible reversed/reversal entry expires,
   * or null if none are waiting to expire. Used by the UI to hide entries cleanly if left open.
   */
  fun nextReversedExpiryMs(
    entries: List<LedgerEntry>,
    nowMs: Long = System.currentTimeMillis(),
    retentionMs: Long = REVERSED_ENTRY_VISIBILITY_MS,
  ): Long? {
    val entryById = entries.associateBy { it.id }
    return entries
      .mapNotNull { entry ->
        val reversalTimeMs = reversalTimestampMs(entry, entryById) ?: return@mapNotNull null
        val expiryMs = reversalTimeMs + retentionMs
        expiryMs.takeIf { it > nowMs }
      }
      .minOrNull()
  }

  private fun reversalTimestampMs(
    entry: LedgerEntry,
    entryById: Map<String, LedgerEntry>,
  ): Long? = when {
    entry.isReversed -> {
      entry.reversedAt?.toDate()?.time
        ?: entry.reversedByEntryId?.let { entryById[it]?.createdAt?.toDate()?.time }
    }
    entry.isReversal -> {
      entry.createdAt?.toDate()?.time
        ?: entry.reversesEntryId?.let { entryById[it]?.reversedAt?.toDate()?.time }
    }
    else -> null
  }

  /** Computes the exact new parent totals after adding one normal entry or reversing one entry. */
  fun applyDelta(
    currentGivenPaise: Long,
    currentReceivedPaise: Long,
    currentEntryCount: Long,
    entryType: LedgerEntryType,
    direction: LedgerDirection,
    amountPaise: Long,
    reversedOriginalDirection: LedgerDirection? = null,
  ): Totals {
    require(amountPaise in MIN_AMOUNT_PAISE..MAX_AMOUNT_PAISE) { "Amount is out of allowed range." }
    var given = currentGivenPaise
    var received = currentReceivedPaise
    when (entryType) {
      LedgerEntryType.ENTRY -> {
        if (direction == LedgerDirection.GIVEN) given += amountPaise else received += amountPaise
      }
      LedgerEntryType.REVERSAL -> {
        val origDir = requireNotNull(reversedOriginalDirection) { "Original entry direction required for reversal." }
        if (origDir == LedgerDirection.GIVEN) given -= amountPaise else received -= amountPaise
      }
    }
    require(given >= 0L && received >= 0L) { "Ledger totals cannot become negative." }
    return Totals(
      totalGivenPaise = given,
      totalReceivedPaise = received,
      netPaise = given - received,
      entryCount = currentEntryCount + 1L,
    )
  }

  /**
   * Produces the three headline numbers (You will receive, You will pay, Net balance)
   * oriented from either the creator's or the accepted recipient's viewpoint.
   */
  fun balanceSummary(relationship: LedgerRelationship, isViewerCreator: Boolean): BalanceSummary {
    val receivable = if (isViewerCreator) relationship.totalGivenPaise else relationship.totalReceivedPaise
    val payable = if (isViewerCreator) relationship.totalReceivedPaise else relationship.totalGivenPaise
    val net = receivable - payable
    val counterparty = if (isViewerCreator) relationship.contactName else relationship.ownerDisplayName
    val direction = when {
      net > 0L -> BalanceDirection.RECEIVABLE
      net < 0L -> BalanceDirection.PAYABLE
      else -> BalanceDirection.SETTLED
    }
    val headline = when (direction) {
      BalanceDirection.RECEIVABLE -> "$counterparty owes you ${formatPaise(net)}"
      BalanceDirection.PAYABLE -> "You owe $counterparty ${formatPaise(abs(net))}"
      BalanceDirection.SETTLED -> "Settled / No outstanding balance"
    }
    return BalanceSummary(
      receivablePaise = receivable,
      payablePaise = payable,
      netPaise = net,
      direction = direction,
      counterpartyName = counterparty,
      netHeadline = headline,
    )
  }

  /**
   * Calculates the Company Ledger settlement for one employee's monthly payroll.
   * Strictly filters to:
   * - scopeType == "COMPANY" (PERSONAL ledgers never affect company payroll)
   * - matching companyId
   * - matching ownerUid (when provided)
   * - explicit linkedEmployeeId == employeeId (never guesses by name or mobile)
   *
   * Sign convention from employee's pay perspective:
   * - totalReceivedPaise - totalGivenPaise > 0: company owes employee -> +₹ added to salary
   * - totalReceivedPaise - totalGivenPaise < 0: employee owes company -> −₹ deducted from salary
   */
  fun companyLedgerSettlementForEmployee(
    relationships: List<LedgerRelationship>,
    companyId: String,
    ownerUid: String,
    employeeId: String,
    maxDeductionPaise: Long? = null,
  ): CompanyPayrollSettlement {
    if (companyId.isBlank() || employeeId.isBlank()) {
      return CompanyPayrollSettlement(0L, emptyMap())
    }
    val eligible = relationships
      .filter { rel ->
        rel.id.isNotBlank() &&
          rel.scopeType == com.example.data.model.LedgerScopeType.COMPANY.name &&
          rel.companyId == companyId &&
          (ownerUid.isBlank() || rel.ownerUid == ownerUid) &&
          rel.linkedEmployeeId == employeeId
      }
      .sortedBy { it.id }

    if (eligible.isEmpty()) return CompanyPayrollSettlement(0L, emptyMap())

    val balances = eligible.mapNotNull { rel ->
      val signed = rel.totalReceivedPaise - rel.totalGivenPaise
      if (signed == 0L) null else rel.id to signed
    }
    if (balances.isEmpty()) return CompanyPayrollSettlement(0L, emptyMap())

    val positiveSum = balances.filter { it.second > 0L }.sumOf { it.second }
    val negativeAbsSum = balances.filter { it.second < 0L }.sumOf { abs(it.second) }
    val rawNet = positiveSum - negativeAbsSum

    if (maxDeductionPaise == null || rawNet >= 0L || -rawNet <= maxDeductionPaise.coerceAtLeast(0L)) {
      return CompanyPayrollSettlement(
        netSettlementPaise = rawNet,
        allocations = linkedMapOf<String, Long>().apply {
          balances.forEach { (id, signed) -> put(id, signed) }
        },
      )
    }

    // Cap total net deduction to available pay while leaving any unrecovered remainder open in the ledger.
    var remainingToDeduct = maxDeductionPaise.coerceAtLeast(0L) + positiveSum
    val allocations = linkedMapOf<String, Long>()
    for ((id, signed) in balances) {
      if (signed > 0L) {
        allocations[id] = signed
      }
    }
    for ((id, signed) in balances) {
      if (signed < 0L && remainingToDeduct > 0L) {
        val take = minOf(abs(signed), remainingToDeduct)
        if (take > 0L) {
          allocations[id] = -take
          remainingToDeduct -= take
        }
      }
    }
    val actualNet = allocations.values.sum()
    return CompanyPayrollSettlement(
      netSettlementPaise = actualNet,
      allocations = allocations,
    )
  }

  /**
   * Finds COMPANY-scoped ledger relationships owned by the company that belong to [employeeId]
   * so the approved employee can view their give-and-take ledger from their own login.
   *
   * Matches explicit [LedgerRelationship.linkedEmployeeId] == [employeeId], or an unlinked
   * COMPANY contact whose normalized mobile uniquely matches [employeeMobile] / [fallbackMobile]
   * (length >= 7). Never matches PERSONAL ledgers or ambiguous duplicate phone numbers.
   */
  fun findCompanyLedgerMatchesForEmployee(
    relationships: List<LedgerRelationship>,
    companyId: String,
    ownerUid: String,
    employeeId: String,
    employeeMobile: String,
    fallbackMobile: String? = null,
    isMobileUniqueAmongEmployees: Boolean = true,
  ): List<LedgerRelationship> {
    if (companyId.isBlank() || employeeId.isBlank()) return emptyList()
    val candidateMobiles = if (isMobileUniqueAmongEmployees) {
      listOfNotNull(employeeMobile, fallbackMobile)
        .map { normalizeMobile(it) }
        .filter { it.length >= 7 }
        .toSet()
    } else {
      emptySet()
    }
    return relationships.filter { rel ->
      rel.id.isNotBlank() &&
        rel.scopeType == com.example.data.model.LedgerScopeType.COMPANY.name &&
        rel.companyId == companyId &&
        (ownerUid.isBlank() || rel.ownerUid == ownerUid) &&
        (
          rel.linkedEmployeeId == employeeId ||
            (rel.linkedEmployeeId.isNullOrBlank() &&
              candidateMobiles.isNotEmpty() &&
              rel.contactMobileNormalized in candidateMobiles)
          )
    }
  }

  /** Aggregates totals across multiple relationships from the active viewer's perspective. */
  fun aggregateBalances(items: List<Pair<LedgerRelationship, Boolean>>): BalanceSummary {
    var totalReceivable = 0L
    var totalPayable = 0L
    for ((rel, isCreator) in items) {
      val s = balanceSummary(rel, isCreator)
      if (s.netPaise > 0L) totalReceivable += s.netPaise
      else if (s.netPaise < 0L) totalPayable += abs(s.netPaise)
    }
    val net = totalReceivable - totalPayable
    val direction = when {
      net > 0L -> BalanceDirection.RECEIVABLE
      net < 0L -> BalanceDirection.PAYABLE
      else -> BalanceDirection.SETTLED
    }
    val headline = when (direction) {
      BalanceDirection.RECEIVABLE -> "Overall to receive ${formatPaise(net)}"
      BalanceDirection.PAYABLE -> "Overall to pay ${formatPaise(abs(net))}"
      BalanceDirection.SETTLED -> "All accounts settled"
    }
    return BalanceSummary(
      receivablePaise = totalReceivable,
      payablePaise = totalPayable,
      netPaise = net,
      direction = direction,
      counterpartyName = "",
      netHeadline = headline,
    )
  }

  /** Formats a single ledger entry from the viewer's perspective with plain-language wording. */
  fun formatEntryForViewer(
    entry: LedgerEntry,
    counterpartyName: String,
    isViewerCreator: Boolean,
  ): EntryDisplay {
    val creatorDir = if (entry.direction == LedgerDirection.RECEIVED.name) {
      LedgerDirection.RECEIVED
    } else {
      LedgerDirection.GIVEN
    }
    val viewerDir = if (isViewerCreator) {
      creatorDir
    } else {
      if (creatorDir == LedgerDirection.GIVEN) LedgerDirection.RECEIVED else LedgerDirection.GIVEN
    }
    val amountText = formatPaise(entry.amountPaise)
    val headline = when {
      entry.isReversal -> "Reversal (${amountText})"
      viewerDir == LedgerDirection.GIVEN -> "Given to $counterpartyName: $amountText"
      else -> "Received from $counterpartyName: $amountText"
    }
    return EntryDisplay(
      entry = entry,
      viewerDirection = viewerDir,
      headline = headline,
      isReversed = entry.isReversed,
      isReversal = entry.isReversal,
    )
  }

  fun oppositeDirection(direction: String): String =
    if (direction == LedgerDirection.GIVEN.name) LedgerDirection.RECEIVED.name else LedgerDirection.GIVEN.name

  fun oppositeDirection(direction: LedgerDirection): LedgerDirection =
    if (direction == LedgerDirection.GIVEN) LedgerDirection.RECEIVED else LedgerDirection.GIVEN

  /** Parses user-entered rupee string (e.g. "5000", "5,000.50") strictly into exact paise Long. */
  fun parseRupeesToPaise(input: String): Long? {
    val cleaned = input.trim().replace(",", "").replace("₹", "").trim()
    if (cleaned.isEmpty()) return null
    if (!Regex("^\\d+(\\.\\d{1,2})?$").matches(cleaned)) return null
    return try {
      val bd = BigDecimal(cleaned).movePointRight(2).setScale(0, RoundingMode.UNNECESSARY)
      val paise = bd.longValueExact()
      if (paise in MIN_AMOUNT_PAISE..MAX_AMOUNT_PAISE) paise else null
    } catch (_: Exception) {
      null
    }
  }

  /** Formats integer paise in Indian rupee style (e.g. 700000 -> "₹7,000", 700050 -> "₹7,000.50"). */
  fun formatPaise(paise: Long, includeSign: Boolean = false): String {
    val absPaise = abs(paise)
    val rupees = absPaise / 100L
    val remPaise = absPaise % 100L
    val indiaLocale = Locale.Builder().setLanguage("en").setRegion("IN").build()
    val formatter = NumberFormat.getNumberInstance(indiaLocale)
    val formattedRupees = formatter.format(rupees)
    val body = if (remPaise == 0L) {
      "₹$formattedRupees"
    } else {
      "₹$formattedRupees.${remPaise.toString().padStart(2, '0')}"
    }
    return when {
      paise < 0L -> "−$body"
      includeSign && paise > 0L -> "+$body"
      else -> body
    }
  }

  /** Normalizes a phone number to digits only for duplicate checks and identity labels. */
  fun normalizeMobile(raw: String): String =
    raw.filter { it.isDigit() }.let { digits ->
      if (digits.length > 10 && digits.startsWith("91")) digits.removePrefix("91") else digits
    }

  /** Normalizes email to lowercase trimmed form. */
  fun normalizeEmail(raw: String?): String? =
    raw?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }

  fun isValidEmail(raw: String): Boolean {
    val trimmed = raw.trim()
    return trimmed.length in 5..150 && Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$").matches(trimmed)
  }

  /** Builds a deterministic, rule-safe Firestore document ID slug for custom categories. */
  fun normalizeCategorySlug(raw: String): String =
    raw.trim()
      .lowercase(Locale.ROOT)
      .replace(Regex("[^a-z0-9]+"), "_")
      .trim('_')
      .take(60)

  /** Combines predefined categories with scoped custom categories without duplicates. */
  fun mergeCategories(custom: List<LedgerCategory>): List<LedgerCategoryOption> {
    val builtIn = PredefinedLedgerCategory.entries.map {
      LedgerCategoryOption(id = it.id, name = it.displayName, isCustom = false)
    }
    val seenSlugs = builtIn.map { normalizeCategorySlug(it.name) }.toMutableSet()
    val customOptions = custom
      .sortedBy { it.name.lowercase(Locale.ROOT) }
      .mapNotNull { cat ->
        val slug = normalizeCategorySlug(cat.name).ifBlank { cat.slug }
        if (slug.isBlank() || !seenSlugs.add(slug)) null
        else LedgerCategoryOption(id = slug, name = cat.name.trim(), isCustom = true)
      }
    return builtIn + customOptions
  }

  /** Checks whether a proposed custom category duplicates a predefined or existing scoped custom category. */
  fun isDuplicateCategory(name: String, existingCustom: List<LedgerCategory>): Boolean {
    val slug = normalizeCategorySlug(name)
    if (slug.isBlank()) return true
    if (PredefinedLedgerCategory.entries.any { normalizeCategorySlug(it.displayName) == slug }) return true
    return existingCustom.any { normalizeCategorySlug(it.name) == slug || it.slug == slug }
  }

  /** Checks for duplicate mobile/email within the same relationship scope (never merges across companies). */
  fun findDuplicateContact(
    existing: List<LedgerRelationship>,
    mobile: String,
    email: String?,
    excludeId: String? = null,
  ): LedgerRelationship? {
    val normMobile = normalizeMobile(mobile)
    val normEmail = normalizeEmail(email)
    return existing.firstOrNull { rel ->
      rel.id != excludeId && (
        (normMobile.length >= 7 && rel.contactMobileNormalized == normMobile) ||
          (normEmail != null && rel.contactEmailNormalized == normEmail)
        )
    }
  }

  /** Generates a high-entropy single-use invite code using SecureRandom (unambiguous uppercase characters). */
  fun generateInviteCode(): String {
    val chars = CharArray(INVITE_LENGTH) {
      INVITE_ALPHABET[secureRandom.nextInt(INVITE_ALPHABET.length)]
    }
    return String(chars)
  }

  /** Generates a safe, unique deterministic request ID for idempotent entry creation. */
  fun generateRequestId(prefix: String = "le"): String =
    "${prefix}_${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().replace("-", "").take(12)}"
}
