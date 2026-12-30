package com.blagoslov333.money.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.blagoslov333.money.bridge.BridgeConstants
import com.blagoslov333.money.domain.AccountKind
import com.blagoslov333.money.domain.Category
import com.blagoslov333.money.parser.ParsedLineItem
import com.blagoslov333.money.parser.ParsedReceipt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MoneyRepositorySeamTest {

    private lateinit var db: MoneyDatabase
    private lateinit var repo: MoneyRepository
    private lateinit var backupManager: BackupManager
    private lateinit var bridgeProvider: RoomBudgetBridgeProvider
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, MoneyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = MoneyRepository(db, clockDate = { LocalDate.of(2026, 12, 22) })
        backupManager = BackupManager(context, db, repo)
        bridgeProvider = RoomBudgetBridgeProvider(repo)
        tempDir = File(context.cacheDir, "backup_test_${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        db.close()
        tempDir.deleteRecursively()
    }

    private fun sampleReceipt(
        sourceType: String,
        merchant: String = "Lidl",
        slug: String = "lidl",
        date: LocalDate = LocalDate.of(2026, 12, 6),
        totalCents: Long = 2485L,
        qrPayload: String? = "50291482*0041928*2026-12-06*17:42:11*24.85",
        sumReconciled: Boolean = true,
        items: List<ParsedLineItem> = listOf(
            ParsedLineItem("КИС.МЛ. ВЕРЕЯ 400Г", "кисело мляко верея 400г", 1.0, 82L, 82L, "Б", Category.DAIRY_AND_EGGS, "Млечни", 0.92),
            ParsedLineItem("BAH.", "ван", 1.0, 2403L, 2403L, "Б", Category.OTHER, "Некатегоризиран", 0.40),
        ),
    ): ParsedReceipt = ParsedReceipt(
        sourceType = sourceType,
        fileName = if (sourceType.contains("pdf")) "lidl.pdf" else "lidl.jpg",
        merchantName = merchant,
        merchantSlug = slug,
        merchantRaw = merchant,
        eik = "131071587",
        storeAddress = "гр. Варна",
        receiptDate = date,
        receiptTime = "17:42:11",
        currencyDetected = "EUR_BGN_DUAL",
        totalCents = totalCents,
        itemsSumCents = items.sumOf { it.lineTotalCents },
        sumDeltaCents = items.sumOf { it.lineTotalCents } - totalCents,
        sumReconciled = sumReconciled,
        qrVerified = qrPayload != null,
        qrPayload = qrPayload,
        items = items,
        vatLines = emptyList(),
        rawLines = emptyList(),
        warnings = emptyList(),
    )

    @Test
    fun qrPhotoThenDigitalPdfUpgradesAtomicallyWithoutDoubleDebitAndPreservesManualEdits() = runTest {
        repo.addAccount("card_main", "Основна карта", AccountKind.OPERATIONAL, 145_000L)
        repo.addAccount("reserve", "Резервен буфер", AccountKind.RESERVE, 250_000L)

        // 1. Ingest QR photo (24.85 EUR)
        val photoOutcome = repo.ingestReceipt(sampleReceipt("photo_ocr"), "card_main")
        assertTrue(photoOutcome is IngestOutcome.Created)
        val receiptId = (photoOutcome as IngestOutcome.Created).receiptId

        assertEquals(142_515L, repo.getAccount("card_main")!!.balanceCents)

        // 2. User manually corrects low-confidence item "BAH." -> Fruits & Veg
        val photoItems = repo.getReceiptItems(receiptId)
        val lowItem = photoItems.first { it.rawName == "BAH." }
        repo.correctLineItem(lowItem.id, Category.FRUITS_AND_VEG, rememberRule = true)

        // 3. Later the user shares Lidl Plus PDF with same QR (24.85 EUR)
        val pdfItems = listOf(
            ParsedLineItem("КИС.МЛ. ВЕРЕЯ 400Г", "кисело мляко верея 400г", 1.0, 82L, 82L, "Б", Category.DAIRY_AND_EGGS, "Млечни", 0.96),
            ParsedLineItem("BAH.", "ван", 1.0, 2403L, 2403L, "Б", Category.OTHER, "Некатегоризиран", 0.40),
        )
        val pdfOutcome = repo.ingestReceipt(sampleReceipt("lidl_plus_pdf", items = pdfItems), "card_main")
        assertTrue("Expected UpgradedFromPhoto, got $pdfOutcome", pdfOutcome is IngestOutcome.UpgradedFromPhoto)
        val upgraded = pdfOutcome as IngestOutcome.UpgradedFromPhoto
        assertEquals(receiptId, upgraded.receiptId)
        assertEquals(0L, upgraded.deltaCents)

        // Operational balance debited ONCE (-2485), Reserve untouched
        assertEquals(142_515L, repo.getAccount("card_main")!!.balanceCents)
        assertEquals(250_000L, repo.getAccount("reserve")!!.balanceCents)
        assertEquals(1, repo.getAllReceipts().size)
        assertEquals("lidl_plus_pdf", repo.getAllReceipts().first().sourceType)

        // Manual correction preserved on upgraded item!
        val upgradedItems = repo.getReceiptItems(receiptId)
        val upgradedLow = upgradedItems.first { it.rawName == "BAH." }
        assertEquals(Category.FRUITS_AND_VEG, upgradedLow.category)
        assertTrue(upgradedLow.manuallyCorrected)

        // 4. Sharing same PDF again skips cleanly with zero debit
        val dupOutcome = repo.ingestReceipt(sampleReceipt("lidl_plus_pdf", items = pdfItems), "card_main")
        assertTrue(dupOutcome is IngestOutcome.DuplicateSkipped)
        assertEquals(142_515L, repo.getAccount("card_main")!!.balanceCents)
    }

    @Test
    fun nonQrMisreadPhotoThenDigitalPdfUpgradesAndAdjustsBalanceByExactDelta() = runTest {
        repo.addAccount("card_main", "Карта", AccountKind.OPERATIONAL, 100_000L)

        // Photo without QR misread as 2400 cents (unreconciled)
        val photo = sampleReceipt(
            sourceType = "photo_ocr",
            date = LocalDate.of(2026, 12, 10),
            totalCents = 2400L,
            qrPayload = null,
            sumReconciled = false,
            items = listOf(ParsedLineItem("ПИЛ.ФИЛ.", "пилешко филе", 1.0, 2400L, 2400L, "Б", Category.MEAT_AND_FISH, "Месо", 0.70)),
        )
        val r1 = repo.ingestReceipt(photo, "card_main")
        assertTrue(r1 is IngestOutcome.Created)
        assertEquals(97_600L, repo.getAccount("card_main")!!.balanceCents)

        // Digital PDF for same purchase has exact total 2485 cents
        val pdf = sampleReceipt(
            sourceType = "lidl_plus_pdf",
            date = LocalDate.of(2026, 12, 10),
            totalCents = 2485L,
            qrPayload = null,
            sumReconciled = true,
            items = listOf(ParsedLineItem("ПИЛ.ФИЛ.", "пилешко филе", 1.0, 2485L, 2485L, "Б", Category.MEAT_AND_FISH, "Месо", 0.96)),
        )
        val r2 = repo.ingestReceipt(pdf, "card_main")
        assertTrue("Expected UpgradedFromPhoto, got $r2", r2 is IngestOutcome.UpgradedFromPhoto)
        assertEquals(85L, (r2 as IngestOutcome.UpgradedFromPhoto).deltaCents)
        // Adjusted strictly by -85 (total debit = 2485)
        assertEquals(97_515L, repo.getAccount("card_main")!!.balanceCents)
        assertEquals(1, repo.getAllReceipts().size)
    }

    @Test
    fun twoIdenticalNonQrSameDayCoffeesReturnAmbiguousMatchNeedsChoice() = runTest {
        repo.addAccount("card_main", "Карта", AccountKind.OPERATIONAL, 50_000L)
        val coffee = sampleReceipt(
            sourceType = "photo_ocr",
            merchant = "Billa",
            slug = "billa",
            date = LocalDate.of(2026, 12, 15),
            totalCents = 250L,
            qrPayload = null,
            items = listOf(ParsedLineItem("КАФЕ ЕСПРЕСО", "кафе еспресо", 1.0, 250L, 250L, "Б", Category.DRINKS_AND_COFFEE, "Кафе", 0.95)),
        )
        val first = repo.ingestReceipt(coffee, "card_main")
        assertTrue(first is IngestOutcome.Created)

        val second = repo.ingestReceipt(coffee, "card_main")
        assertTrue("Expected AmbiguousMatchNeedsChoice, got $second", second is IngestOutcome.AmbiguousMatchNeedsChoice)
        // Balance NOT debited until user picks Merge vs Keep Separate
        assertEquals(49_750L, repo.getAccount("card_main")!!.balanceCents)

        // Explicit Keep Separate creates second row cleanly
        val separate = repo.ingestReceipt(coffee, "card_main", resolution = DuplicateResolution.KEEP_SEPARATE)
        assertTrue(separate is IngestOutcome.Created)
        assertEquals(49_500L, repo.getAccount("card_main")!!.balanceCents)
        assertEquals(2, repo.getAllReceipts().size)
    }

    @Test
    fun corruptBackupFailsInStagingWithoutTouchingLiveDbAndValidJsonCsvRoundTrip() = runTest {
        repo.addAccount("card_main", "Основна карта", AccountKind.OPERATIONAL, 100_000L)
        repo.ingestReceipt(sampleReceipt("lidl_plus_pdf"), "card_main")
        repo.upsertGoal(id = 0L, title = "Застраховка", allocatedCents = 15_000L, targetCents = 40_000L)

        // Export JSON + CSV
        val jsonFile = File(tempDir, "backup.json")
        val csvFile = File(tempDir, "items.csv")
        assertTrue(backupManager.exportToFile(ExportFormat.JSON, jsonFile).isSuccess)
        assertTrue(backupManager.exportToFile(ExportFormat.CSV, csvFile).isSuccess)
        assertTrue(csvFile.readText().contains("КИС.МЛ. ВЕРЕЯ 400Г"))

        // Corrupt backup must fail in staging leaving live DB untouched
        val corruptFile = File(tempDir, "corrupt.json").apply { writeText("{{{NOT VALID JSON OR SQLITE") }
        val corruptRes = backupManager.restoreFromFile(corruptFile)
        assertTrue(corruptRes is RestoreResult.Failed)
        assertEquals(97_515L, repo.getAccount("card_main")!!.balanceCents)
        assertEquals(1, repo.getAllReceipts().size)

        // Mutate live DB then restore from valid JSON backup -> restores exact prior state!
        repo.addAccount("extra_acc", "Временна", AccountKind.OPERATIONAL, 5_000L)
        assertEquals(2, repo.getAllAccounts().size)

        val restoreRes = backupManager.restoreFromFile(jsonFile)
        assertTrue("Expected RestoreResult.Success, got $restoreRes", restoreRes is RestoreResult.Success)
        assertEquals(1, repo.getAllAccounts().size)
        assertEquals(97_515L, repo.getAccount("card_main")!!.balanceCents)
        assertEquals(1, repo.getAllReceipts().size)
    }

    @Test
    fun clearSampleDataWipesOnlySampleRowsPreservingRealUserData() = runTest {
        repo.seedSampleData(YearMonth.of(2026, 12))
        assertTrue(repo.getAllAccounts().any { it.isSample })
        assertTrue(repo.getAllReceipts().any { it.isSample })

        // Add real user account and real user receipt
        repo.addAccount("real_card", "Моята карта", AccountKind.OPERATIONAL, 80_000L, isSample = false)
        repo.ingestReceipt(sampleReceipt("lidl_plus_pdf", qrPayload = "50999999*0000001*2026-12-20*10:00:00*24.85"), "real_card", isSample = false)

        repo.clearSampleData()
        assertFalse(repo.getAllAccounts().any { it.isSample })
        assertFalse(repo.getAllReceipts().any { it.isSample })
        assertEquals(1, repo.getAllAccounts().size)
        assertEquals("real_card", repo.getAllAccounts().first().id)
        assertEquals(1, repo.getAllReceipts().size)
    }

    @Test
    fun bridgeProviderAndObserveTodayStateMeet50msSloOn5000Items() = runTest {
        repo.addAccount("card_main", "Основна карта", AccountKind.OPERATIONAL, 200_000L)
        repo.addAccount("cc_1", "Кредитна карта", AccountKind.CREDIT_CARD, 8_500L)
        repo.addAccount("reserve", "Резерв", AccountKind.RESERVE, 300_000L)
        repo.upsertObligation(0L, "Вода", Category.BILLS_AND_RENT, 1_950L, 20, "card_main")
        repo.upsertGoal(0L, "Застраховка", 18_000L, 40_000L)

        // Bulk insert 5,000 items across 50 receipts
        val items100 = (1..100).map { i ->
            ParsedLineItem("ПРОДУКТ $i 500Г", "продукт $i 500г", 1.0, 100L, 100L, "Б", Category.PANTRY_STAPLES, "Храни", 0.92)
        }
        for (r in 1..50) {
            repo.ingestReceipt(
                sampleReceipt(
                    sourceType = "lidl_plus_pdf",
                    date = LocalDate.of(2026, 12, (r % 28) + 1),
                    totalCents = 10_000L,
                    qrPayload = "50291482*00${10000 + r}*2026-12-${"%02d".format((r % 28) + 1)}*12:00:00*100.00",
                    items = items100,
                ),
                accountId = "card_main",
            )
        }

        // Warmup query once, then time steady-state observeTodayState <= 50 ms
        repo.observeTodayState(YearMonth.of(2026, 12)).first()
        val t0 = System.nanoTime()
        val today = repo.observeTodayState(YearMonth.of(2026, 12)).first()
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
        assertTrue("observeTodayState took ${elapsedMs}ms (>50ms)", elapsedMs <= 50.0)
        assertEquals(300_000L, today.summary.reserveTotalCents)

        val bridgeCtx = bridgeProvider.exportBudgetContext(YearMonth.of(2026, 12))
        assertEquals(BridgeConstants.SCHEMA_VERSION, bridgeCtx.schemaVersion)
        assertEquals(14, bridgeCtx.categoryBudgets.size)
    }

    @Test
    fun creditCardLimitVsOwedFullLifecyclePreservesAccountingLogic() = runTest {
        val ym = YearMonth.of(2026, 12)
        repo.addAccount("card_main", "Основна карта", AccountKind.OPERATIONAL, 100_000L)
        repo.addAccount("cash", "В брой", AccountKind.OPERATIONAL, 20_000L)
        // Credit card with 1,500.00 EUR limit and 0.00 EUR spent/owed -> must NOT reduce Safe-to-Spend!
        repo.addAccount("cc_1", "Кредитна карта", AccountKind.CREDIT_CARD, balanceCents = 0L, creditLimitCents = 150_000L)

        val initialToday = repo.computeTodayState(ym)
        assertEquals(120_000L, initialToday.summary.safeToSpendCents)
        assertEquals(0L, initialToday.summary.creditCardUnpaidCents)
        val cc0 = repo.getAccount("cc_1")!!
        assertEquals(150_000L, cc0.creditLimitCents)
        assertEquals(150_000L, cc0.availableCreditCents)

        // Spend 85.00 EUR on credit card -> owed = 85, available = 1415, Safe-to-Spend drops by 85
        repo.recordQuickExpense(8_500L, Category.DINING_OUT, "Вечеря", accountId = "cc_1")
        val afterSpend = repo.computeTodayState(ym)
        assertEquals(111_500L, afterSpend.summary.safeToSpendCents)
        assertEquals(8_500L, afterSpend.summary.creditCardUnpaidCents)
        assertEquals(141_500L, repo.getAccount("cc_1")!!.availableCreditCents)

        // Repay 85.00 EUR from Operational -> Credit Card -> Safe-to-Spend delta == 0!
        repo.recordTransfer("card_main", "cc_1", 8_500L, note = "Погасяване")
        val afterRepay = repo.computeTodayState(ym)
        assertEquals(111_500L, afterRepay.summary.safeToSpendCents)
        assertEquals(0L, afterRepay.summary.creditCardUnpaidCents)
        assertEquals(150_000L, repo.getAccount("cc_1")!!.availableCreditCents)

        // Cash advance: Transfer 100.00 EUR Credit Card -> Cash -> Cash +100, CC owed +100, Safe-to-Spend delta == 0!
        val trId = repo.recordTransfer("cc_1", "cash", 10_000L, note = "Теглене в брой")
        val afterAdvance = repo.computeTodayState(ym)
        assertEquals(30_000L, repo.getAccount("cash")!!.balanceCents)
        assertEquals(10_000L, repo.getAccount("cc_1")!!.balanceCents)
        assertEquals(140_000L, repo.getAccount("cc_1")!!.availableCreditCents)
        assertEquals(111_500L, afterAdvance.summary.safeToSpendCents)

        // Undo/delete transfer reverses BOTH accounts cleanly
        repo.deleteTransfer(trId)
        assertEquals(20_000L, repo.getAccount("cash")!!.balanceCents)
        assertEquals(0L, repo.getAccount("cc_1")!!.balanceCents)
        assertEquals(150_000L, repo.getAccount("cc_1")!!.availableCreditCents)
    }

    @Test
    fun fullCrudAccountsObligationsGoalsIncomesExpensesAndReceiptsReconcilesEveryCent() = runTest {
        val ym = YearMonth.of(2026, 12)
        repo.addAccount("card_main", "Карта", AccountKind.OPERATIONAL, 100_000L)
        repo.addAccount("cash", "В брой", AccountKind.OPERATIONAL, 50_000L)
        repo.addAccount("temp_acc", "Временна", AccountKind.OPERATIONAL, 10_000L)

        // Edit & archive account
        repo.updateAccount("temp_acc", "Редактирана", AccountKind.OPERATIONAL, 25_000L, 0L)
        assertEquals("Редактирана", repo.getAccount("temp_acc")!!.name)
        assertEquals(25_000L, repo.getAccount("temp_acc")!!.balanceCents)
        repo.archiveAccount("temp_acc")
        assertEquals(2, repo.getAllAccounts().size)

        // Custom Obligations: Rent + Phone -> edit, delete, settle from Cash, unsettle
        val rentId = repo.upsertObligation(0L, "Наем", Category.BILLS_AND_RENT, 45_000L, 5, "card_main")
        val phoneId = repo.upsertObligation(0L, "Телефон", Category.SUBSCRIPTIONS_SERVICES, 2_000L, 18, "card_main")
        repo.upsertObligation(rentId, "Наем Варна", Category.BILLS_AND_RENT, 47_500L, 5, "card_main")
        repo.deleteObligation(phoneId)

        val beforePay = repo.computeTodayState(ym).summary.safeToSpendCents // 1500 - 475 = 1025
        assertEquals(102_500L, beforePay)

        // Pay Rent from Cash -> Cash drops by 475, Safe-to-Spend unchanged (1025), appears in History & Budget!
        repo.settleObligationManually(rentId, ym, paidFromAccountId = "cash")
        assertEquals(2_500L, repo.getAccount("cash")!!.balanceCents)
        assertEquals(beforePay, repo.computeTodayState(ym).summary.safeToSpendCents)
        assertEquals(47_500L, repo.computeBudgetState(ym).totalSpentCents)
        assertTrue(repo.computeUnifiedHistory(ym).any { it is UnifiedHistoryEntry.ExpenseEntry && it.expense.title == "Наем Варна" })

        // Unsettle Rent -> restores Cash to 500, removes linked tx, Safe-to-Spend unchanged!
        repo.unsettleObligation(rentId, ym)
        assertEquals(50_000L, repo.getAccount("cash")!!.balanceCents)
        assertEquals(beforePay, repo.computeTodayState(ym).summary.safeToSpendCents)
        assertEquals(0L, repo.computeBudgetState(ym).totalSpentCents)

        // Income CRUD (add to cash, move & edit to card, delete)
        val incId = repo.addIncome("Заплата", 200_000L, "cash")
        assertEquals(250_000L, repo.getAccount("cash")!!.balanceCents)
        repo.updateIncome(incId, "Заплата + Бонус", 220_000L, "card_main")
        assertEquals(50_000L, repo.getAccount("cash")!!.balanceCents)
        assertEquals(320_000L, repo.getAccount("card_main")!!.balanceCents)
        repo.deleteIncome(incId)
        assertEquals(100_000L, repo.getAccount("card_main")!!.balanceCents)

        // Manual Expense CRUD (add, edit amount + switch account, delete)
        val expId = repo.recordQuickExpense(1_200L, Category.DINING_OUT, "Обяд", accountId = "card_main")
        assertEquals(98_800L, repo.getAccount("card_main")!!.balanceCents)
        repo.updateManualTransaction(expId, "Обяд център", Category.DINING_OUT, 1_500L, "cash", "с колеги")
        assertEquals(100_000L, repo.getAccount("card_main")!!.balanceCents)
        assertEquals(48_500L, repo.getAccount("cash")!!.balanceCents)
        repo.deleteManualTransaction(expId)
        assertEquals(50_000L, repo.getAccount("cash")!!.balanceCents)

        // Receipt delete refunds parent account
        val created = repo.ingestReceipt(sampleReceipt("lidl_plus_pdf"), "card_main") as IngestOutcome.Created
        assertEquals(97_515L, repo.getAccount("card_main")!!.balanceCents)
        repo.deleteReceipt(created.receiptId)
        assertEquals(100_000L, repo.getAccount("card_main")!!.balanceCents)

        // Goal CRUD + contribute/withdraw
        val goalId = repo.upsertGoal(0L, "Почивка", 10_000L, 50_000L)
        repo.contributeToGoal(goalId, +5_000L)
        assertEquals(15_000L, repo.computeTodayState(ym).summary.goalsAllocatedCents)
        repo.contributeToGoal(goalId, -3_000L)
        assertEquals(12_000L, repo.computeTodayState(ym).summary.goalsAllocatedCents)
        repo.deleteGoal(goalId)
        assertEquals(0L, repo.computeTodayState(ym).summary.goalsAllocatedCents)
    }

    @Test
    fun realUserStartsWithZeroFakeBudgetsAndAnalyticsMatchesAllMovements() = runTest {
        val ym = YearMonth.of(2026, 12)
        repo.addAccount("card_main", "Карта", AccountKind.OPERATIONAL, 100_000L)
        repo.addAccount("reserve", "Резерв", AccountKind.RESERVE, 200_000L)
        repo.addAccount("cc_1", "Кредитна", AccountKind.CREDIT_CARD, balanceCents = 5_000L, creditLimitCents = 150_000L)

        // Zero fake default limits!
        val cleanBudget = repo.computeBudgetState(ym)
        assertFalse(cleanBudget.hasAnyLimits)
        assertEquals(0L, cleanBudget.totalLimitCents)

        // Real obligations sync cleanly into BILLS_AND_RENT without inventing limits elsewhere
        repo.upsertObligation(0L, "Наем", Category.BILLS_AND_RENT, 45_000L, 5, "card_main")
        repo.upsertObligation(0L, "Ток", Category.BILLS_AND_RENT, 7_500L, 15, "card_main")
        repo.syncBillsBudgetToObligations(ym)
        val synced = repo.computeBudgetState(ym)
        assertEquals(52_500L, synced.totalLimitCents)

        // Analytics: Net Worth = 1000 + 2000 - 50 = 2950; CashFlow tracks real income & expense
        repo.addIncome("Заплата", 180_000L, "card_main")
        repo.ingestReceipt(sampleReceipt("lidl_plus_pdf"), "card_main")
        repo.recordQuickExpense(1_000L, Category.DINING_OUT, "Кафе", accountId = "card_main")
        repo.recordTransfer("card_main", "reserve", 20_000L)

        val history = repo.computeUnifiedHistory(ym)
        assertEquals(4, history.size)
        val analytics = repo.computeMonthlyAnalytics(ym)
        assertEquals(180_000L, analytics.cashFlow.totalIncomeCents)
        assertEquals(3_485L, analytics.cashFlow.totalExpenseCents)
        assertEquals(176_515L, analytics.cashFlow.netFlowCents)
        assertEquals(471_515L, analytics.netWorthCents) // (1000+1800-24.85-10-200) + (2000+200) - 50 = 4715.15
        assertEquals(1, analytics.topMerchants.size)
        assertEquals("Lidl", analytics.topMerchants.first().merchantName)

        // Clearing real limits returns to 0
        repo.clearMonthBudgetLimits(ym)
        assertEquals(0L, repo.computeBudgetState(ym).totalLimitCents)
    }

    @Test
    fun photoSaveSixMonthAssetTrendPeriodStatsAndReinforcedFilterAllReconcile() = runTest {
        val dec = YearMonth.of(2026, 12)
        repo.addAccount("card_main", "Основна карта", AccountKind.OPERATIONAL, 100_000L)
        repo.addAccount("cash", "В брой", AccountKind.OPERATIONAL, 50_000L)
        repo.addAccount("cc_1", "Кредитна", AccountKind.CREDIT_CARD, balanceCents = 0L, creditLimitCents = 150_000L)

        // Photo Save on manual transaction + update + backup round-trip
        val txId = repo.recordQuickExpense(
            amountCents = 1_655L,
            category = Category.DINING_OUT,
            title = "Пържено пиле",
            accountId = "cash",
            date = LocalDate.of(2026, 12, 14),
            note = "обяд",
            photoUris = listOf("/files/tx_photos/meal1.jpg", "/files/tx_photos/bon1.jpg"),
        )
        val histDec1 = repo.computeUnifiedHistory(dec)
        val savedExp = histDec1.filterIsInstance<UnifiedHistoryEntry.ExpenseEntry>().first { it.expense.id == txId }.expense
        assertEquals(listOf("/files/tx_photos/meal1.jpg", "/files/tx_photos/bon1.jpg"), savedExp.photoUris)

        // Add Nov income + expense & Dec income + transfer to test 6-month trend, period stats & filter
        repo.addIncome("Заплата Ноември", 200_000L, "card_main", date = LocalDate.of(2026, 11, 25))
        repo.recordQuickExpense(40_000L, Category.BILLS_AND_RENT, "Наем Ноември", "card_main", date = LocalDate.of(2026, 11, 5))
        repo.addIncome("Заплата Декември", 250_000L, "card_main", date = LocalDate.of(2026, 12, 20))
        repo.recordTransfer("card_main", "cash", 20_000L, date = LocalDate.of(2026, 12, 21), note = "банкомат")

        // 6-month asset trend reconciles exact historical balance walk-back
        val trend = repo.computeSixMonthAssetTrend(dec)
        assertEquals(6, trend.size)
        val novPt = trend[4]
        val decPt = trend[5]
        assertEquals(YearMonth.of(2026, 11), novPt.yearMonth)
        assertEquals(YearMonth.of(2026, 12), decPt.yearMonth)
        assertEquals(250_000L, decPt.incomeCents)
        assertEquals(1_655L, decPt.expenseCents)
        // Dec net = +2483.45 -> Dec end balance - Nov end balance == exactly +2483.45!
        assertEquals(decPt.incomeCents - decPt.expenseCents, decPt.endBalanceCents - novPt.endBalanceCents)

        // Period stats: MONTHLY vs YEARLY
        val pMonth = repo.computePeriodStats(dec, StatsPeriod.MONTHLY)
        assertEquals(250_000L, pMonth.totalIncomeCents)
        assertEquals(1_655L, pMonth.totalExpenseCents)
        assertEquals(1, pMonth.expenseSlices.size)
        assertEquals(100.0, pMonth.expenseSlices.first().sharePct, 0.1)

        val pYear = repo.computePeriodStats(dec, StatsPeriod.YEARLY)
        assertEquals(450_000L, pYear.totalIncomeCents)
        assertEquals(41_655L, pYear.totalExpenseCents)
        assertEquals(2, pYear.expenseSlices.size)

        // Weekly & Yearly Monthly buckets
        val weeks = repo.computeWeeklyBuckets(dec)
        assertTrue(weeks.size >= 4)
        assertEquals(250_000L, weeks.sumOf { it.incomeCents })
        val yearMonths = repo.computeYearMonthlyBuckets(2026)
        assertEquals(12, yearMonths.size)
        assertEquals(450_000L, yearMonths.sumOf { it.incomeCents })

        // Reinforced multi-account filter (only Cash selected -> 0% income, 100% expense, +200 EUR transfer-in!)
        val cashFilter = repo.computeReinforcedFilterSummary(dec, selectedAccountIds = setOf("cash"), selectedExpenseCategories = null)
        assertEquals(0, cashFilter.incomePct)
        assertEquals(100, cashFilter.expensePct)
        assertEquals(20_000L, cashFilter.matchedTransferNetCents)
        val cashAccStat = cashFilter.accountStats.first { it.account.id == "cash" }
        assertEquals(20_000L, cashAccStat.transferInCents)
        assertEquals(1_655L, cashAccStat.expenseCents)
    }
}
