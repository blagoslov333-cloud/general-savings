package com.blagoslov333.money

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.blagoslov333.money.capture.CaptureCoordinator
import com.blagoslov333.money.capture.OcrEngineAdapter
import com.blagoslov333.money.capture.PdfTextAdapter
import com.blagoslov333.money.capture.QrDecoderAdapter
import com.blagoslov333.money.capture.ReadUriResult
import com.blagoslov333.money.capture.UriReaderAdapter
import com.blagoslov333.money.data.BackupManager
import com.blagoslov333.money.data.DormantBridgeExporter
import com.blagoslov333.money.data.DormantBridgeExporterFactory
import com.blagoslov333.money.data.MoneyDatabase
import com.blagoslov333.money.data.MoneyRepository
import com.blagoslov333.money.domain.AccountKind
import com.blagoslov333.money.domain.Category
import com.blagoslov333.money.domain.SuperGroup
import com.blagoslov333.money.parser.ParsedLineItem
import com.blagoslov333.money.parser.ParsedReceipt
import com.blagoslov333.money.ui.AnalyticsViewModel
import com.blagoslov333.money.ui.BiometricGate
import com.blagoslov333.money.ui.BiometricLockController
import com.blagoslov333.money.ui.BudgetViewModel
import com.blagoslov333.money.ui.CaptureViewModel
import com.blagoslov333.money.ui.EurFormatter
import com.blagoslov333.money.ui.HistoryFilter
import com.blagoslov333.money.ui.MoreViewModel
import com.blagoslov333.money.ui.OnboardingViewModel
import com.blagoslov333.money.ui.RadarViewModel
import com.blagoslov333.money.ui.ReceiptsViewModel
import com.blagoslov333.money.ui.TodayViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppSeamTest {

    private lateinit var db: MoneyDatabase
    private lateinit var repo: MoneyRepository
    private lateinit var coordinator: CaptureCoordinator
    private lateinit var backupManager: BackupManager
    private lateinit var bridgeExporter: DormantBridgeExporter
    private val ym = YearMonth.of(2026, 12)
    private val today = LocalDate.of(2026, 12, 22)

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, MoneyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = MoneyRepository(db, clockDate = { today })
        backupManager = BackupManager(ctx, db, repo)
        bridgeExporter = DormantBridgeExporterFactory.create(repo)
        coordinator = CaptureCoordinator(
            repo = repo,
            qrDecoder = QrDecoderAdapter { null },
            ocrEngine = OcrEngineAdapter { emptyList() },
            pdfTextAdapter = PdfTextAdapter { emptyList() },
            uriReader = UriReaderAdapter { ReadUriResult(ByteArray(0), "application/octet-stream", "empty") },
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun todayDisplaysExactEurOnlySafeToSpendWithZeroBannedJargon() = runTest {
        // 1450.00 + 180.00 - 156.60 obligations - 300.00 goals = 1,173.40 € (Reserve 2500 excluded!)
        repo.addAccount("card_main", "Основна карта", AccountKind.OPERATIONAL, 145_000L)
        repo.addAccount("cash", "В брой", AccountKind.OPERATIONAL, 18_000L)
        repo.addAccount("reserve", "Резервен буфер", AccountKind.RESERVE, 250_000L)
        repo.upsertObligation(0L, "Вода и наем", Category.BILLS_AND_RENT, 15_660L, 28, "card_main")
        repo.upsertGoal(0L, "Застраховка", 30_000L, 60_000L)

        val vm = TodayViewModel(repo, ym)
        val state = vm.state.first { it.summary.operationalTotalCents == 163_000L }

        assertEquals("1,173.40 €", state.safeToSpendFormatted)
        assertEquals("1,173.40 €", EurFormatter.formatEur(117_340L))
        assertFalse(state.safeToSpendFormatted.contains("лв"))
        assertFalse(state.dailyPaceFormatted.contains("лв"))
        assertEquals(0, state.pendingReviewCount)
    }

    @Test
    fun budgetExpands4SuperGroupsIntoExact18CanonicalCategories() = runTest {
        val vm = BudgetViewModel(repo, ym)
        val initial = vm.state.first { it.superGroups.size == 4 }
        val counts = initial.superGroups.associate { it.superGroup to it.categories.size }
        assertEquals(8, counts[SuperGroup.FOOD_AND_HOME])
        assertEquals(6, counts[SuperGroup.PERSONAL_HEALTH_HOME])
        assertEquals(3, counts[SuperGroup.BILLS_AND_TRANSIT])
        assertEquals(1, counts[SuperGroup.DINING_AND_LEISURE])
        assertEquals(18, counts.values.sum())

        vm.toggleSuperGroup(SuperGroup.FOOD_AND_HOME)
        assertEquals(SuperGroup.FOOD_AND_HOME, vm.expandedGroup.value)
        vm.updateCategoryLimit(Category.FRUITS_AND_VEG, 8_000L)
        val updated = vm.state.first { s ->
            s.superGroups.flatMap { it.categories }.first { it.category == Category.FRUITS_AND_VEG }.limitCents == 8_000L
        }
        assertEquals(8_000L, updated.superGroups.flatMap { it.categories }.first { it.category == Category.FRUITS_AND_VEG }.limitCents)
    }

    @Test
    fun addingCreditCardReducesSafeToSpendAndRepaymentPreservesSafeToSpend() = runTest {
        repo.addAccount("card_main", "Основна карта", AccountKind.OPERATIONAL, 100_000L)
        val moreVm = MoreViewModel(repo, backupManager, bridgeExporter, ym)
        val todayVm = TodayViewModel(repo, ym)

        val before = todayVm.state.first { it.summary.safeToSpendCents == 100_000L }.summary.safeToSpendCents

        // Add Credit Card with 85.00 EUR unpaid balance -> Safe-to-Spend drops by 85.00 EUR
        moreVm.addAccount("Кредитна карта", AccountKind.CREDIT_CARD, 8_500L)
        val afterCc = todayVm.state.first { it.summary.creditCardUnpaidCents == 8_500L }
        assertEquals(before - 8_500L, afterCc.summary.safeToSpendCents)

        // Repay Credit Card via AccountTransfer -> Safe-to-Spend changes by 0.00 EUR!
        val ccId = repo.getAllAccounts().first { it.kind == AccountKind.CREDIT_CARD }.id
        moreVm.recordTransfer("card_main", ccId, 8_500L)
        val afterRepay = todayVm.state.first { it.summary.creditCardUnpaidCents == 0L }
        assertEquals(before - 8_500L, afterRepay.summary.safeToSpendCents)
        assertEquals(91_500L, afterRepay.summary.operationalTotalCents)
    }

    @Test
    fun oneTapReviewFixRemovesTodayReviewCardAndPriceRadarFindsChickenUnder50ms() = runTest {
        repo.addAccount("card_main", "Карта", AccountKind.OPERATIONAL, 100_000L)
        repo.ingestReceipt(
            ParsedReceipt(
                sourceType = "lidl_plus_pdf", fileName = "a.pdf", merchantName = "Lidl", merchantSlug = "lidl",
                merchantRaw = "Lidl", eik = "", storeAddress = "", receiptDate = LocalDate.of(2026, 12, 10),
                receiptTime = "12:00:00", currencyDetected = "EUR", totalCents = 929L, itemsSumCents = 929L,
                sumDeltaCents = 0L, sumReconciled = true, qrVerified = true, qrPayload = "QR1",
                items = listOf(
                    ParsedLineItem("ПИЛ.ФИЛ. ОХЛ", "пилешко филе охладено", 1.0, 740L, 740L, "Б", Category.MEAT_AND_FISH, "Месо", 0.94),
                    ParsedLineItem("БАН.", "бан.", 1.0, 189L, 189L, "Б", Category.OTHER, "За преглед", 0.40),
                ),
                vatLines = emptyList(), rawLines = emptyList(), warnings = emptyList(),
            ),
            "card_main",
        )
        repo.ingestReceipt(
            ParsedReceipt(
                sourceType = "kaufland_card_pdf", fileName = "b.pdf", merchantName = "Kaufland", merchantSlug = "kaufland",
                merchantRaw = "Kaufland", eik = "", storeAddress = "", receiptDate = LocalDate.of(2026, 12, 20),
                receiptTime = "12:00:00", currencyDetected = "EUR", totalCents = 720L, itemsSumCents = 720L,
                sumDeltaCents = 0L, sumReconciled = true, qrVerified = true, qrPayload = "QR2",
                items = listOf(
                    ParsedLineItem("ПИЛ.ФИЛ. ОХЛ", "пилешко филе охладено", 1.0, 720L, 720L, "Б", Category.MEAT_AND_FISH, "Месо", 0.95),
                ),
                vatLines = emptyList(), rawLines = emptyList(), warnings = emptyList(),
            ),
            "card_main",
        )

        val todayVm = TodayViewModel(repo, ym)
        val receiptsVm = ReceiptsViewModel(repo)
        val radarVm = RadarViewModel(repo)

        assertEquals(1, todayVm.state.first { it.pendingReviewCount == 1 }.pendingReviewCount)

        // 1-tap category fix on "БАН." clears Today review card and persists learned rule
        val lowItem = repo.getAllReceipts().flatMap { it.items }.first { it.rawName == "БАН." }
        receiptsVm.fixItemCategory(lowItem.id, Category.FRUITS_AND_VEG)
        assertEquals(0, todayVm.state.first { it.pendingReviewCount == 0 }.pendingReviewCount)
        assertEquals(Category.FRUITS_AND_VEG, repo.getLearnedRulesMap()["бан."])

        // Price Radar search "пиле" -> 730 cents median across Kaufland & Lidl in <= 50 ms
        radarVm.refreshHistory()
        val t0 = System.nanoTime()
        radarVm.updateQuery("пиле")
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
        assertTrue("Radar search took ${elapsedMs}ms (>50ms)", elapsedMs <= 50.0)
        val results = radarVm.results.value
        assertEquals(1, results.size)
        assertEquals(730L, results[0].medianUnitPriceCents)
        assertEquals(listOf("Kaufland", "Lidl"), results[0].stores)
    }

    @Test
    fun lockedAppQueuesShareIntentBehindBiometricGateAndOnboardingCompletesCleanly() = runTest {
        var authPrompted = false
        var approveNext = false
        val fakeGate = BiometricGate { onSuccess, onFailure ->
            authPrompted = true
            if (approveNext) onSuccess() else onFailure("Отказано")
        }

        val lockController = BiometricLockController(initiallyLocked = true, gate = fakeGate)
        lockController.enqueueSharedUri("content://downloads/lidl.pdf", "application/pdf")
        assertTrue(lockController.isLocked.value)
        assertNotNull(lockController.pendingShare.value)

        // Attempt unlock while biometric fails -> stays locked, URI stays queued
        lockController.requestUnlock()
        assertTrue(authPrompted)
        assertTrue(lockController.isLocked.value)

        // Approve biometric -> unlocks and delivers queued Share URI!
        approveNext = true
        lockController.requestUnlock()
        assertFalse(lockController.isLocked.value)
        val delivered = lockController.consumePendingShare()
        assertEquals("content://downloads/lidl.pdf", delivered?.first)
        assertNull(lockController.pendingShare.value)

        // 3-step onboarding with sample mode + 3-tap quick expense
        val onboardingVm = OnboardingViewModel(repo, ym)
        onboardingVm.completeWithSampleData()
        assertTrue(repo.getMetaFlag(MoneyRepository.META_ONBOARDING_DONE, false))
        assertTrue(repo.getAllAccounts().any { it.isSample })

        val captureVm = CaptureViewModel(repo, coordinator)
        captureVm.toggleFabDock()
        assertTrue(captureVm.fabExpanded.value)
        captureVm.recordQuickExpense(amountCents = 450L, category = Category.DINING_OUT, accountId = "sample_card")
        assertFalse(captureVm.fabExpanded.value)
    }

    @Test
    fun onboardingCreditCardZeroOwedCustomBillsUnifiedHistoryAndSharedMonthSwitcherWorkLogically() = runTest {
        val sharedMonth = MutableStateFlow(ym)
        val onboardingVm = OnboardingViewModel(repo, ym)
        onboardingVm.completeWithRealData(
            cardBalanceCents = 150_000L,
            cashBalanceCents = 20_000L,
            reserveBalanceCents = 300_000L,
            obligations = listOf(
                Triple("Наем", 45_000L, 5),
                Triple("Телефон", 2_000L, 18),
            ),
            creditCardLimitCents = 150_000L,
            creditCardOwedCents = 0L,
            obligationCategories = mapOf("Наем" to Category.BILLS_AND_RENT, "Телефон" to Category.SUBSCRIPTIONS_SERVICES),
        )

        val todayVm = TodayViewModel(repo, sharedMonth)
        val budgetVm = BudgetViewModel(repo, sharedMonth)
        val receiptsVm = ReceiptsViewModel(repo, sharedMonth)
        val analyticsVm = AnalyticsViewModel(repo, sharedMonth)
        val moreVm = MoreViewModel(repo, backupManager, bridgeExporter, sharedMonth)

        // Safe-to-Spend = 1500 + 200 - 0 (CC unused!) - 470 (Наем+Телефон) = 1230.00 EUR
        val tState = todayVm.state.first { it.accounts.size == 4 }
        assertEquals(123_000L, tState.summary.safeToSpendCents)
        assertEquals(0L, tState.summary.creditCardUnpaidCents)
        val cc = tState.accounts.first { it.kind == AccountKind.CREDIT_CARD }
        assertEquals(150_000L, cc.availableCreditCents)

        // Budget has ZERO fake limits (only BILLS_AND_RENT synced to 470 EUR from real obligations)
        val bState = budgetVm.state.first { it.totalLimitCents == 47_000L }
        assertEquals(47_000L, bState.totalLimitCents)

        // Unified History captures Income + Transfer + Paid Bill + Quick Expense and filters cleanly
        moreVm.addIncome("Заплата", 200_000L, "card_main")
        moreVm.recordTransfer("card_main", "cash_wallet", 10_000L, "Теглене банкомат")
        val rent = moreVm.state.first { it.obligations.isNotEmpty() }.obligations.first { it.title == "Наем" }
        moreVm.settleObligation(rent.id, paidFromAccountId = "card_main")

        val hAll = receiptsVm.historyState.first { it.entries.size == 3 }
        assertEquals(200_000L, hAll.totalIncomeCents)
        assertEquals(45_000L, hAll.totalExpenseCents)

        receiptsVm.setFilter(HistoryFilter.TRANSFERS)
        val hTransfers = receiptsVm.historyState.first { it.filter == HistoryFilter.TRANSFERS }
        assertEquals(1, hTransfers.entries.size)

        // Month switcher propagates cleanly to Analytics & Today
        val aDec = analyticsVm.state.first { it.cashFlow.totalIncomeCents == 200_000L }
        assertEquals(155_000L, aDec.cashFlow.netFlowCents)
        todayVm.nextMonth()
        assertEquals(YearMonth.of(2027, 1), analyticsVm.currentMonth.value)
    }
}
