package com.example.domain

import com.example.data.model.LedgerCategory
import com.example.data.model.LedgerDirection
import com.example.data.model.LedgerEntry
import com.example.data.model.LedgerEntryType
import com.example.data.model.LedgerRelationship
import com.example.data.model.LedgerScopeType
import com.example.data.model.LedgerShareStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerCalculatorTest {

  private fun entry(
    id: String,
    direction: LedgerDirection,
    amountPaise: Long,
    type: LedgerEntryType = LedgerEntryType.ENTRY,
    reversesEntryId: String? = null,
    reversedByEntryId: String? = null,
  ) = LedgerEntry(
    id = id,
    relationshipId = "rel_1",
    ownerUid = "owner_1",
    entryType = type.name,
    direction = direction.name,
    amountPaise = amountPaise,
    categoryId = "other",
    categoryName = "Other",
    date = "2026-12-25",
    createdByUid = "owner_1",
    createdByName = "Owner",
    reversesEntryId = reversesEntryId,
    reversedByEntryId = reversedByEntryId,
  )

  private fun relationship(
    totalGivenPaise: Long,
    totalReceivedPaise: Long,
    ownerName: String = "Govind Traders",
    contactName: String = "Rahul Sharma",
    mobile: String = "9876543210",
    email: String? = "rahul@example.com",
  ) = LedgerRelationship(
    id = "rel_1",
    ownerUid = "owner_1",
    scopeType = LedgerScopeType.COMPANY.name,
    companyId = "comp_1",
    ownerDisplayName = ownerName,
    contactName = contactName,
    contactMobile = mobile,
    contactMobileNormalized = LedgerCalculator.normalizeMobile(mobile),
    contactEmail = email,
    contactEmailNormalized = LedgerCalculator.normalizeEmail(email),
    shareStatus = LedgerShareStatus.CONNECTED.name,
    totalGivenPaise = totalGivenPaise,
    totalReceivedPaise = totalReceivedPaise,
    netPaise = totalGivenPaise - totalReceivedPaise,
  )

  @Test
  fun givenTenThousand_receivedThreeThousand_receivableSevenThousand() {
    val totals = LedgerCalculator.calculateTotalsFromEntries(
      listOf(
        entry("e1", LedgerDirection.GIVEN, 1_000_000L),
        entry("e2", LedgerDirection.RECEIVED, 300_000L),
      ),
    )
    assertEquals(1_000_000L, totals.totalGivenPaise)
    assertEquals(300_000L, totals.totalReceivedPaise)
    assertEquals(700_000L, totals.netPaise)

    val rel = relationship(totals.totalGivenPaise, totals.totalReceivedPaise)
    val creatorSummary = LedgerCalculator.balanceSummary(rel, isViewerCreator = true)
    assertEquals(LedgerCalculator.BalanceDirection.RECEIVABLE, creatorSummary.direction)
    assertEquals("Rahul Sharma owes you ₹7,000", creatorSummary.netHeadline)

    // Recipient sees exact mirrored perspective
    val recipientSummary = LedgerCalculator.balanceSummary(rel, isViewerCreator = false)
    assertEquals(LedgerCalculator.BalanceDirection.PAYABLE, recipientSummary.direction)
    assertEquals(300_000L, recipientSummary.receivablePaise)
    assertEquals(1_000_000L, recipientSummary.payablePaise)
    assertEquals(-700_000L, recipientSummary.netPaise)
    assertEquals("You owe Govind Traders ₹7,000", recipientSummary.netHeadline)
  }

  @Test
  fun givenThreeThousand_receivedTenThousand_payableSevenThousand() {
    val totals = LedgerCalculator.calculateTotalsFromEntries(
      listOf(
        entry("e1", LedgerDirection.GIVEN, 300_000L),
        entry("e2", LedgerDirection.RECEIVED, 1_000_000L),
      ),
    )
    assertEquals(-700_000L, totals.netPaise)
    val rel = relationship(totals.totalGivenPaise, totals.totalReceivedPaise)
    val summary = LedgerCalculator.balanceSummary(rel, isViewerCreator = true)
    assertEquals(LedgerCalculator.BalanceDirection.PAYABLE, summary.direction)
    assertEquals("You owe Rahul Sharma ₹7,000", summary.netHeadline)
  }

  @Test
  fun equalGivenAndReceived_isSettledZero() {
    val totals = LedgerCalculator.calculateTotalsFromEntries(
      listOf(
        entry("e1", LedgerDirection.GIVEN, 500_000L),
        entry("e2", LedgerDirection.RECEIVED, 500_000L),
      ),
    )
    assertEquals(0L, totals.netPaise)
    val summary = LedgerCalculator.balanceSummary(
      relationship(totals.totalGivenPaise, totals.totalReceivedPaise),
      isViewerCreator = true,
    )
    assertEquals(LedgerCalculator.BalanceDirection.SETTLED, summary.direction)
    assertEquals("Settled / No outstanding balance", summary.netHeadline)
  }

  @Test
  fun partialRepayments_exactPaisePrecisionNoFloatDrift() {
    val entries = listOf(
      entry("e1", LedgerDirection.GIVEN, LedgerCalculator.parseRupeesToPaise("100.10")!!),
      entry("e2", LedgerDirection.GIVEN, LedgerCalculator.parseRupeesToPaise("200.20")!!),
      entry("e3", LedgerDirection.RECEIVED, LedgerCalculator.parseRupeesToPaise("150.15")!!),
    )
    val totals = LedgerCalculator.calculateTotalsFromEntries(entries)
    assertEquals(30_030L, totals.totalGivenPaise)
    assertEquals(15_015L, totals.totalReceivedPaise)
    assertEquals(15_015L, totals.netPaise)
    assertEquals("₹150.15", LedgerCalculator.formatPaise(totals.netPaise))
  }

  @Test
  fun reversal_offsetsOriginalEntryCleanlyWithoutInflatingTotals() {
    val e1 = entry("e1", LedgerDirection.GIVEN, 500_000L, reversedByEntryId = "r1")
    val r1 = entry("r1", LedgerDirection.RECEIVED, 500_000L, type = LedgerEntryType.REVERSAL, reversesEntryId = "e1")
    val totals = LedgerCalculator.calculateTotalsFromEntries(listOf(e1, r1))
    assertEquals(0L, totals.totalGivenPaise)
    assertEquals(0L, totals.totalReceivedPaise)
    assertEquals(0L, totals.netPaise)
    assertEquals(2L, totals.entryCount)

    val delta = LedgerCalculator.applyDelta(
      currentGivenPaise = 500_000L,
      currentReceivedPaise = 0L,
      currentEntryCount = 1L,
      entryType = LedgerEntryType.REVERSAL,
      direction = LedgerDirection.RECEIVED,
      amountPaise = 500_000L,
      reversedOriginalDirection = LedgerDirection.GIVEN,
    )
    assertEquals(0L, delta.totalGivenPaise)
    assertEquals(0L, delta.totalReceivedPaise)
    assertEquals(0L, delta.netPaise)
    assertEquals(2L, delta.entryCount)
  }

  @Test
  fun formatEntryForViewer_flipsDirectionForRecipient() {
    val e = entry("e1", LedgerDirection.GIVEN, 250_000L)
    val creatorView = LedgerCalculator.formatEntryForViewer(e, "Rahul", isViewerCreator = true)
    assertEquals(LedgerDirection.GIVEN, creatorView.viewerDirection)
    assertEquals("Given to Rahul: ₹2,500", creatorView.headline)

    val recipientView = LedgerCalculator.formatEntryForViewer(e, "Govind Traders", isViewerCreator = false)
    assertEquals(LedgerDirection.RECEIVED, recipientView.viewerDirection)
    assertEquals("Received from Govind Traders: ₹2,500", recipientView.headline)
  }

  @Test
  fun parseRupeesToPaise_validAndInvalidInputs() {
    assertEquals(500_000L, LedgerCalculator.parseRupeesToPaise("5,000"))
    assertEquals(500_050L, LedgerCalculator.parseRupeesToPaise("₹5000.5"))
    assertEquals(1L, LedgerCalculator.parseRupeesToPaise("0.01"))
    assertNull(LedgerCalculator.parseRupeesToPaise("0"))
    assertNull(LedgerCalculator.parseRupeesToPaise("-100"))
    assertNull(LedgerCalculator.parseRupeesToPaise("10.123"))
    assertNull(LedgerCalculator.parseRupeesToPaise("abc"))
  }

  @Test
  fun duplicateCategoryAndContactChecks() {
    val existingCats = listOf(
      LedgerCategory(id = "office_rent", name = "Office Rent", slug = "office_rent"),
    )
    assertTrue(LedgerCalculator.isDuplicateCategory("Food", existingCats))
    assertTrue(LedgerCalculator.isDuplicateCategory("  office   rent ", existingCats))
    assertFalse(LedgerCalculator.isDuplicateCategory("Transport", existingCats))

    val merged = LedgerCalculator.mergeCategories(existingCats)
    assertTrue(merged.any { it.name == "Office Rent" && it.isCustom })
    assertTrue(merged.any { it.name == "Travel" && !it.isCustom })

    val existingRels = listOf(relationship(0L, 0L, mobile = "+91 98765 43210", email = "Rahul@Example.com"))
    assertNotNull(LedgerCalculator.findDuplicateContact(existingRels, "9876543210", null))
    assertNotNull(LedgerCalculator.findDuplicateContact(existingRels, "1111111111", "rahul@example.com"))
    assertNull(LedgerCalculator.findDuplicateContact(existingRels, "9123456789", "other@example.com"))
  }

  @Test
  fun inviteCode_hasHighEntropyUnambiguousFormat() {
    val codes = (1..20).map { LedgerCalculator.generateInviteCode() }
    assertEquals(20, codes.toSet().size)
    codes.forEach { code ->
      assertEquals(10, code.length)
      assertTrue(Regex("^[A-Z2-9]{10}$").matches(code))
    }
  }

  @Test
  fun companyLedgerSettlement_companyOwesEmployee_addsPositiveAmount() {
    val rel = relationship(
      totalGivenPaise = 20_000L, // ₹200 given to employee
      totalReceivedPaise = 80_000L, // ₹800 received from employee -> company owes ₹600
    ).copy(id = "rel_c1", linkedEmployeeId = "emp_1")

    val settlement = LedgerCalculator.companyLedgerSettlementForEmployee(
      relationships = listOf(rel),
      companyId = "comp_1",
      ownerUid = "owner_1",
      employeeId = "emp_1",
      maxDeductionPaise = 50_000L,
    )
    assertEquals(60_000L, settlement.netSettlementPaise)
    assertEquals(mapOf("rel_c1" to 60_000L), settlement.allocations)
  }

  @Test
  fun companyLedgerSettlement_employeeOwesCompany_deductsAndCapsToAvailablePay() {
    val rel = relationship(
      totalGivenPaise = 80_000L, // ₹800 given to employee -> employee owes ₹800
      totalReceivedPaise = 0L,
    ).copy(id = "rel_c1", linkedEmployeeId = "emp_1")

    val uncapped = LedgerCalculator.companyLedgerSettlementForEmployee(
      relationships = listOf(rel),
      companyId = "comp_1",
      ownerUid = "owner_1",
      employeeId = "emp_1",
      maxDeductionPaise = 100_000L,
    )
    assertEquals(-80_000L, uncapped.netSettlementPaise)
    assertEquals(mapOf("rel_c1" to -80_000L), uncapped.allocations)

    val capped = LedgerCalculator.companyLedgerSettlementForEmployee(
      relationships = listOf(rel),
      companyId = "comp_1",
      ownerUid = "owner_1",
      employeeId = "emp_1",
      maxDeductionPaise = 50_000L,
    )
    assertEquals(-50_000L, capped.netSettlementPaise)
    assertEquals(mapOf("rel_c1" to -50_000L), capped.allocations)
  }

  @Test
  fun companyLedgerSettlement_multipleMixedBalances_respectsNetCap() {
    val owesEmp = relationship(totalGivenPaise = 0L, totalReceivedPaise = 20_000L)
      .copy(id = "rel_a", linkedEmployeeId = "emp_1") // +200
    val empOwes = relationship(totalGivenPaise = 80_000L, totalReceivedPaise = 0L)
      .copy(id = "rel_b", linkedEmployeeId = "emp_1") // -800

    val capped = LedgerCalculator.companyLedgerSettlementForEmployee(
      relationships = listOf(owesEmp, empOwes),
      companyId = "comp_1",
      ownerUid = "owner_1",
      employeeId = "emp_1",
      maxDeductionPaise = 50_000L, // pay allows net -500 max
    )
    assertEquals(-50_000L, capped.netSettlementPaise)
    assertEquals(20_000L, capped.allocations["rel_a"])
    assertEquals(-70_000L, capped.allocations["rel_b"])
  }

  @Test
  fun companyLedgerSettlement_strictlyExcludesPersonalOtherCompanyAndUnlinked() {
    val personalMatch = relationship(totalGivenPaise = 60_000L, totalReceivedPaise = 0L)
      .copy(id = "rel_p", scopeType = LedgerScopeType.PERSONAL.name, companyId = null, linkedEmployeeId = "emp_1")
    val otherCompany = relationship(totalGivenPaise = 60_000L, totalReceivedPaise = 0L)
      .copy(id = "rel_other", companyId = "comp_2", linkedEmployeeId = "emp_1")
    val unlinked = relationship(totalGivenPaise = 60_000L, totalReceivedPaise = 0L)
      .copy(id = "rel_unlinked", companyId = "comp_1", linkedEmployeeId = null)
    val otherOwner = relationship(totalGivenPaise = 60_000L, totalReceivedPaise = 0L)
      .copy(id = "rel_owner2", ownerUid = "owner_2", companyId = "comp_1", linkedEmployeeId = "emp_1")

    val settlement = LedgerCalculator.companyLedgerSettlementForEmployee(
      relationships = listOf(personalMatch, otherCompany, unlinked, otherOwner),
      companyId = "comp_1",
      ownerUid = "owner_1",
      employeeId = "emp_1",
    )
    assertEquals(0L, settlement.netSettlementPaise)
    assertTrue(settlement.allocations.isEmpty())
  }

  @Test
  fun visibleEntries_hidesReversedAndReversalEntriesAfterOneWeek_keepsActiveAndBalances() {
    val weekMs = LedgerCalculator.REVERSED_ENTRY_VISIBILITY_MS
    val nowMs = 1_700_000_000_000L
    fun ts(epochMs: Long) = com.google.firebase.Timestamp(java.util.Date(epochMs))

    val activeOld = entry("active_old", LedgerDirection.GIVEN, 50_000L)
      .copy(createdAt = ts(nowMs - weekMs * 10))
    val recentOrig = entry("rev_recent_orig", LedgerDirection.GIVEN, 30_000L, reversedByEntryId = "rev_recent_pair")
      .copy(createdAt = ts(nowMs - weekMs * 5), reversedAt = ts(nowMs - weekMs + 60_000L)) // reversed 6d23h59m ago
    val recentPair = entry("rev_recent_pair", LedgerDirection.RECEIVED, 30_000L, type = LedgerEntryType.REVERSAL, reversesEntryId = "rev_recent_orig")
      .copy(createdAt = ts(nowMs - weekMs + 60_000L))
    val expiredOrig = entry("rev_old_orig", LedgerDirection.GIVEN, 20_000L, reversedByEntryId = "rev_old_pair")
      .copy(createdAt = ts(nowMs - weekMs * 2), reversedAt = ts(nowMs - weekMs)) // exactly 7 days ago -> hidden
    val expiredPair = entry("rev_old_pair", LedgerDirection.RECEIVED, 20_000L, type = LedgerEntryType.REVERSAL, reversesEntryId = "rev_old_orig")
      .copy(createdAt = ts(nowMs - weekMs))
    val pendingOrig = entry("rev_pending_orig", LedgerDirection.GIVEN, 10_000L, reversedByEntryId = "rev_pending_pair")
      .copy(reversedAt = null) // server timestamp pending -> stays visible
    val pendingPair = entry("rev_pending_pair", LedgerDirection.RECEIVED, 10_000L, type = LedgerEntryType.REVERSAL, reversesEntryId = "rev_pending_orig")
      .copy(createdAt = null)
    val fallbackExpiredOrig = entry("rev_fb_orig", LedgerDirection.GIVEN, 15_000L, reversedByEntryId = "rev_fb_pair")
      .copy(reversedAt = null) // falls back to paired reversal createdAt
    val fallbackExpiredPair = entry("rev_fb_pair", LedgerDirection.RECEIVED, 15_000L, type = LedgerEntryType.REVERSAL, reversesEntryId = "rev_fb_orig")
      .copy(createdAt = ts(nowMs - weekMs - 1_000L))

    val all = listOf(
      activeOld, recentOrig, recentPair, expiredOrig, expiredPair,
      pendingOrig, pendingPair, fallbackExpiredOrig, fallbackExpiredPair,
    )
    val visibleIds = LedgerCalculator.visibleEntries(all, nowMs).map { it.id }.toSet()
    assertEquals(
      setOf("active_old", "rev_recent_orig", "rev_recent_pair", "rev_pending_orig", "rev_pending_pair"),
      visibleIds,
    )
    assertEquals(nowMs + 60_000L, LedgerCalculator.nextReversedExpiryMs(all, nowMs))
    // Totals must still use all entries (expired reversed pairs cancel out cleanly).
    val totals = LedgerCalculator.calculateTotalsFromEntries(all)
    assertEquals(50_000L, totals.netPaise)
  }

  @Test
  fun findCompanyLedgerMatchesForEmployee_matchesExplicitOrUniqueMobileOnly() {
    val explicit = relationship(50_000L, 0L, mobile = "9000000001")
      .copy(id = "rel_explicit", companyId = "comp_1", linkedEmployeeId = "emp_1")
    val byMobile = relationship(20_000L, 0L, mobile = "+91 98765 43210")
      .copy(id = "rel_mobile", companyId = "comp_1", linkedEmployeeId = null)
    val byFallbackMobile = relationship(10_000L, 0L, mobile = "9111122222")
      .copy(id = "rel_fallback", companyId = "comp_1", linkedEmployeeId = null)
    val otherEmployee = relationship(15_000L, 0L, mobile = "9876543210")
      .copy(id = "rel_other_emp", companyId = "comp_1", linkedEmployeeId = "emp_2")
    val personalSameMobile = relationship(30_000L, 0L, mobile = "9876543210")
      .copy(id = "rel_personal", scopeType = LedgerScopeType.PERSONAL.name, companyId = null, linkedEmployeeId = null)
    val otherCompanySameMobile = relationship(40_000L, 0L, mobile = "9876543210")
      .copy(id = "rel_other_co", companyId = "comp_2", linkedEmployeeId = null)
    val all = listOf(explicit, byMobile, byFallbackMobile, otherEmployee, personalSameMobile, otherCompanySameMobile)

    val uniqueMatches = LedgerCalculator.findCompanyLedgerMatchesForEmployee(
      relationships = all,
      companyId = "comp_1",
      ownerUid = "owner_1",
      employeeId = "emp_1",
      employeeMobile = "9876543210",
      fallbackMobile = "9111122222",
      isMobileUniqueAmongEmployees = true,
    ).map { it.id }.toSet()
    assertEquals(setOf("rel_explicit", "rel_mobile", "rel_fallback"), uniqueMatches)

    // When mobile is duplicated across multiple employees, only explicit linkedEmployeeId matches.
    val ambiguousMatches = LedgerCalculator.findCompanyLedgerMatchesForEmployee(
      relationships = all,
      companyId = "comp_1",
      ownerUid = "owner_1",
      employeeId = "emp_1",
      employeeMobile = "9876543210",
      fallbackMobile = "9111122222",
      isMobileUniqueAmongEmployees = false,
    ).map { it.id }.toSet()
    assertEquals(setOf("rel_explicit"), ambiguousMatches)
  }
}
