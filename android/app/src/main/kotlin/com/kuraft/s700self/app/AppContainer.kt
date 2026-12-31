package com.kuraft.s700self.app

import android.content.Context
import com.kuraft.s700self.data.local.LocalStore
import com.kuraft.s700self.data.nsd.NsdServerFinder
import com.kuraft.s700self.data.scan.CombinedServerFinder
import com.kuraft.s700self.data.scan.LanScanServerFinder
import com.kuraft.s700self.data.scan.ScanningPrinterSetup
import com.kuraft.s700self.data.server.ServerBackup
import com.kuraft.s700self.data.server.ServerCashBox
import com.kuraft.s700self.data.server.ServerCashMachine
import com.kuraft.s700self.data.server.ServerClient
import com.kuraft.s700self.data.server.ServerPrinterSetup
import com.kuraft.s700self.data.server.ServerReceiptPrinter
import com.kuraft.s700self.data.stripe.StripeCardPayments
import com.kuraft.s700self.data.stripe.StripeCardReader
import com.kuraft.s700self.data.stripe.StripeCardRefunds
import com.kuraft.s700self.domain.backup.BackupData
import com.kuraft.s700self.domain.cashbox.ManageCashBox
import com.kuraft.s700self.domain.connection.ChooseServer
import com.kuraft.s700self.domain.connection.FollowServer
import com.kuraft.s700self.domain.connection.PrinterSetup
import com.kuraft.s700self.domain.connection.ServerAddress
import com.kuraft.s700self.domain.connection.ServerAddressRepository
import com.kuraft.s700self.domain.connection.ServerFinder
import com.kuraft.s700self.domain.payment.PayByCard
import com.kuraft.s700self.domain.payment.PayByCash
import com.kuraft.s700self.domain.transaction.DatedTransactionIds
import com.kuraft.s700self.domain.transaction.TransactionIdGenerator
import com.kuraft.s700self.domain.product.ManageProducts
import com.kuraft.s700self.domain.product.ObserveCatalog
import com.kuraft.s700self.domain.product.ProductId
import com.kuraft.s700self.domain.receipt.PrintReceipt
import com.kuraft.s700self.domain.refund.RefundSale
import com.kuraft.s700self.domain.sales.SummarizeSales
import com.kuraft.s700self.domain.settings.SettingsRepository
import com.kuraft.s700self.domain.staff.StaffPin
import com.kuraft.s700self.domain.transaction.TransactionRepository
import com.kuraft.s700self.domain.reader.CardReader
import com.kuraft.s700self.domain.reader.ConnectCardReader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.net.URI
import java.time.Clock
import java.time.ZoneId
import java.util.UUID

class AppContainer(context: Context) {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val local = LocalStore(context, context.getString(R.string.app_name), defaultServer())
    private val server = ServerClient({ local.serverAddress.observe().value })
    val serverFinder: ServerFinder = CombinedServerFinder(NsdServerFinder(context), LanScanServerFinder(context))

    val cardReader: CardReader by lazy { StripeCardReader(context, server, appScope) }
    val connectCardReader: ConnectCardReader by lazy { ConnectCardReader(cardReader) }
    val observeCatalog = ObserveCatalog(local.products)
    val manageProducts = ManageProducts(local.products) { ProductId(UUID.randomUUID().toString()) }
    val settings: SettingsRepository = local.settings
    val staffPin = StaffPin(local.settings)
    val transactions: TransactionRepository = local.transactions
    val summarizeSales = SummarizeSales(local.transactions)
    val backupData by lazy { BackupData(ServerBackup(server), local.products, local.transactions) }
    val staffAlert = ToneStaffAlert()
    private val transactionIds: TransactionIdGenerator = DatedTransactionIds(Clock.systemUTC(), ZoneId.systemDefault())
    val payByCard by lazy { PayByCard(StripeCardPayments(), local.transactions, transactionIds, Clock.systemUTC()) }
    private val cashMachine by lazy { ServerCashMachine(server) }
    val payByCash by lazy { PayByCash(cashMachine, local.transactions, transactionIds, Clock.systemUTC()) }
    private val cashBox by lazy { ServerCashBox(server) }
    val manageCashBox by lazy { ManageCashBox(cashBox, cashMachine, local.transactions, transactionIds, Clock.systemUTC()) }
    val printReceipt by lazy { PrintReceipt(ServerReceiptPrinter(server), local.settings, ZoneId.systemDefault()) }
    val refundSale by lazy { RefundSale(StripeCardRefunds(), cashBox, local.transactions) }
    val serverAddress: ServerAddressRepository = local.serverAddress
    val chooseServer = ChooseServer(local.serverAddress)
    val printerSetup: PrinterSetup by lazy {
        ScanningPrinterSetup(ServerPrinterSetup(server), subnet = { LanScanServerFinder.currentSubnet(context) })
    }

    init {
        appScope.launch { InitialData.seed(local.products) }
        appScope.launch {
            val follow = FollowServer(serverFinder, local.serverAddress)
            while (true) {
                runCatching { follow() }
                delay(FOLLOW_RETRY_MS)
            }
        }
    }

    private fun defaultServer(): ServerAddress? = runCatching {
        val uri = URI(BuildConfig.SERVER_BASE_URL)
        ServerAddress(uri.host!!, if (uri.port > 0) uri.port else DEFAULT_PORT)
    }.getOrNull()

    private companion object {
        const val DEFAULT_PORT = 8000
        const val FOLLOW_RETRY_MS = 30_000L
    }
}
