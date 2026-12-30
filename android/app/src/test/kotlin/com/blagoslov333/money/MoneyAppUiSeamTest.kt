package com.blagoslov333.money

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.blagoslov333.money.capture.CaptureCoordinator
import com.blagoslov333.money.capture.OcrEngineAdapter
import com.blagoslov333.money.capture.PdfTextAdapter
import com.blagoslov333.money.capture.QrDecoderAdapter
import com.blagoslov333.money.capture.ReadUriResult
import com.blagoslov333.money.capture.UriReaderAdapter
import com.blagoslov333.money.data.BackupManager
import com.blagoslov333.money.data.DormantBridgeExporterFactory
import com.blagoslov333.money.data.MoneyDatabase
import com.blagoslov333.money.data.MoneyRepository
import com.blagoslov333.money.domain.AccountKind
import com.blagoslov333.money.domain.Category
import com.blagoslov333.money.ui.AnalyticsViewModel
import com.blagoslov333.money.ui.BlagoslovMoneyTheme
import com.blagoslov333.money.ui.BudgetViewModel
import com.blagoslov333.money.ui.CaptureViewModel
import com.blagoslov333.money.ui.DESC_ACTION_ATTACH
import com.blagoslov333.money.ui.DESC_ACTION_CAMERA
import com.blagoslov333.money.ui.DESC_ACTION_ROCKET
import com.blagoslov333.money.ui.DESC_FAB_MAIN
import com.blagoslov333.money.ui.MoneyAppScaffold
import com.blagoslov333.money.ui.MoreViewModel
import com.blagoslov333.money.ui.RadarViewModel
import com.blagoslov333.money.ui.ReceiptsViewModel
import com.blagoslov333.money.ui.TodayViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h915dp-xxhdpi")
class MoneyAppUiSeamTest {

    private val composeRule = createComposeRule()
    private var db: MoneyDatabase? = null

    private val dbCleanupRule = object : TestWatcher() {
        override fun finished(description: Description) {
            db?.close()
            db = null
        }
    }

    @get:Rule
    val ruleChain: RuleChain = RuleChain.outerRule(dbCleanupRule).around(composeRule)

    private lateinit var repo: MoneyRepository
    private val ym = YearMonth.of(2026, 12)
    private val today = LocalDate.of(2026, 12, 22)

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val database = Room.inMemoryDatabaseBuilder(ctx, MoneyDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        db = database
        repo = MoneyRepository(database, clockDate = { today })
        runBlocking {
            repo.addAccount("card_main", "Основна карта", AccountKind.OPERATIONAL, 145_000L)
            repo.addAccount("cash", "В брой", AccountKind.OPERATIONAL, 18_000L)
            repo.addAccount("reserve", "Резервен буфер", AccountKind.RESERVE, 250_000L)
            repo.upsertObligation(0L, "Сметки", Category.BILLS_AND_RENT, 15_660L, 28, "card_main")
            repo.upsertGoal(0L, "Застраховка", 30_000L, 60_000L)
        }
    }

    @Test
    fun todayRendersEurOnlyZeroJargonThreeIconFabAndBudgetSuperGroupExpansion() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val database = requireNotNull(db)
        val backupManager = BackupManager(ctx, database, repo)
        val bridgeExporter = DormantBridgeExporterFactory.create(repo)
        val coordinator = CaptureCoordinator(
            repo = repo,
            qrDecoder = QrDecoderAdapter { null },
            ocrEngine = OcrEngineAdapter { emptyList() },
            pdfTextAdapter = PdfTextAdapter { emptyList() },
            uriReader = UriReaderAdapter { ReadUriResult(ByteArray(0), "application/pdf", "a.pdf") },
        )
        val todayVm = TodayViewModel(repo, ym)
        val budgetVm = BudgetViewModel(repo, ym)
        val receiptsVm = ReceiptsViewModel(repo)
        val radarVm = RadarViewModel(repo)
        val analyticsVm = AnalyticsViewModel(repo, ym)
        val moreVm = MoreViewModel(repo, backupManager, bridgeExporter, ym)
        val captureVm = CaptureViewModel(repo, coordinator)

        composeRule.setContent {
            BlagoslovMoneyTheme {
                MoneyAppScaffold(
                    todayVm = todayVm,
                    budgetVm = budgetVm,
                    receiptsVm = receiptsVm,
                    radarVm = radarVm,
                    analyticsVm = analyticsVm,
                    moreVm = moreVm,
                    captureVm = captureVm,
                    exportDir = File(ctx.cacheDir, "ui_exports"),
                    onRequestCameraCapture = {},
                    onRequestFilePicker = {},
                    onRequestRestoreBackup = {},
                    onBiometricToggleChanged = {},
                )
            }
        }

        // 1. Today screen renders exact EUR-only hero (1,173.40 €) and ZERO banned jargon or BGN
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("1,173.40 €").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("1,173.40 €").assertIsDisplayed()
        for (banned in listOf("лв.", "JSON", "кохорти", "бенчмарк", "OCR")) {
            assertEquals(
                "Banned string '$banned' must not appear on primary Today tab",
                0,
                composeRule.onAllNodesWithText(banned, substring = true, ignoreCase = true).fetchSemanticsNodes().size,
            )
        }

        // 2. Tap 'Как е изчислено?' expands transparent accounting formula on Today
        composeRule.onNodeWithText("Как е изчислено?").performClick()
        composeRule.onNodeWithText("Налични (Карти и в брой)").assertIsDisplayed()
        composeRule.onNodeWithText("Неплатени сметки за месеца").assertIsDisplayed()

        // 3. Center '+' FAB reveals exactly 3 stock icon-only actions (zero explanatory body text)
        composeRule.onNodeWithContentDescription(DESC_FAB_MAIN).performClick()
        composeRule.onNodeWithContentDescription(DESC_ACTION_CAMERA).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(DESC_ACTION_ATTACH).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(DESC_ACTION_ROCKET).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Снимай касов бон").fetchSemanticsNodes().size)
        composeRule.onNodeWithContentDescription(DESC_FAB_MAIN).performClick()

        // 4. Switch to Budget tab and expand Super-Group -> canonical Categories appear (with zero fake limits!)
        composeRule.onNodeWithText("Бюджет").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Храна и дом").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Храна и дом").performClick()
        composeRule.onNodeWithText("Плодове и зеленчуци").assertIsDisplayed()
        composeRule.onNodeWithText("Млечни и яйца").assertIsDisplayed()

        // 5. Switch to More tab -> open Add Account -> Credit Card shows distinct Limit and Owed fields!
        composeRule.onNodeWithText("Още").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("+ Сметка").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("+ Сметка").performClick()
        composeRule.onNodeWithText("Кредитна карта").performClick()
        composeRule.onNodeWithText("Кредитен лимит (€)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Изхарчено / Дължимо сега (€)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Отказ").performClick()

        // 6. Open Transfer dialog -> both From and To account pickers are visible & interactive!
        composeRule.onNodeWithText(" Превод").performClick()
        composeRule.onNodeWithText("От сметка").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Към сметка").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Отказ").performClick()

        // 7. Switch to Receipts/History -> verify all 5 Money Manager ledger tabs & Reinforced Filter!
        composeRule.onNodeWithText("Бележки").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Дневно").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Дневно").assertIsDisplayed()
        composeRule.onNodeWithText("Календар").performClick()
        composeRule.onNodeWithText("Пн").assertIsDisplayed()
        composeRule.onNodeWithText("Седмично").performClick()
        composeRule.onNodeWithText("Месечно").performClick()
        composeRule.onNodeWithText("Общо").performClick()
        composeRule.onNodeWithText("Детайлен филтър").performClick()
        composeRule.onNodeWithText("СМЕТКИ").assertIsDisplayed()
        composeRule.onNodeWithText("РАЗХОДИ").assertIsDisplayed()
        composeRule.onNodeWithText("Филтрирай").performClick()

        // 8. Open Stats -> verify Pie Charts & Asset Graphs screens render cleanly!
        composeRule.onNodeWithText("Графики и активи").performClick()
        composeRule.onNodeWithText("Статистика").assertIsDisplayed()
        composeRule.onNodeWithText("Обща статистика").performClick()
        composeRule.onNodeWithText("Баланс (Net Worth)").assertIsDisplayed()
    }
}
