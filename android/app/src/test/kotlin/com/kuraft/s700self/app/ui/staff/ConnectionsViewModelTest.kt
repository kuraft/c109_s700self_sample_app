package com.kuraft.s700self.app.ui.staff

import com.kuraft.s700self.domain.connection.ChooseServer
import com.kuraft.s700self.domain.connection.FoundPrinter
import com.kuraft.s700self.domain.connection.FoundServer
import com.kuraft.s700self.domain.connection.PaperWidth
import com.kuraft.s700self.domain.connection.PrinterSettings
import com.kuraft.s700self.domain.connection.PrinterSetup
import com.kuraft.s700self.domain.connection.ServerAddress
import com.kuraft.s700self.domain.connection.ServerAddressRepository
import com.kuraft.s700self.domain.connection.ServerFinder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ConnectionsViewModelTest {
    private class Addresses : ServerAddressRepository {
        val flow = MutableStateFlow<ServerAddress?>(null)
        override fun observe(): StateFlow<ServerAddress?> = flow
        override suspend fun save(address: ServerAddress) {
            flow.value = address
        }
        override suspend fun replace(expected: ServerAddress, address: ServerAddress) =
            flow.compareAndSet(expected, address)
    }

    private class Printers : PrinterSetup {
        var selected: String? = null
        var paperWidth = PaperWidth.MM58
        var down = false
        var findDown = false
        override suspend fun find(): List<FoundPrinter> {
            if (findDown) throw IOException("down")
            return listOf(FoundPrinter("192.168.1.20:9100", "TM-m30III"))
        }
        override suspend fun settings(): PrinterSettings {
            if (down) throw IOException("down")
            return PrinterSettings(selected, paperWidth)
        }
        override suspend fun select(address: String) {
            selected = address
        }
        override suspend fun selectPaperWidth(width: PaperWidth) {
            if (down) throw IOException("down")
            paperWidth = width
        }
    }

    private val servers = MutableStateFlow(listOf(FoundServer("raspi", "192.168.1.10", 8000)))
    private val addresses = Addresses()
    private val printers = Printers()
    private lateinit var vm: ConnectionsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val finder = object : ServerFinder {
            override fun find() = servers
        }
        vm = ConnectionsViewModel(addresses, finder, ChooseServer(addresses), printers)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun selectsFoundServerAndPrinter() {
        vm.open()
        assertEquals(servers.value, vm.state.value.foundServers)
        vm.selectServer(servers.value.single())
        assertEquals(ServerAddress("192.168.1.10", 8000, "raspi"), addresses.flow.value)

        val found = vm.state.value.foundPrinters.single()
        vm.selectPrinter(found.address)
        assertEquals("192.168.1.20:9100", vm.state.value.printer)
    }

    @Test
    fun selectsPaperWidth() {
        vm.open()
        assertEquals(PaperWidth.MM58, vm.state.value.paperWidth)
        vm.selectPaperWidth(PaperWidth.MM80)
        assertEquals(PaperWidth.MM80, vm.state.value.paperWidth)
        assertEquals(PaperWidth.MM80, printers.paperWidth)

        printers.down = true
        vm.selectPaperWidth(PaperWidth.MM58)
        assertTrue(vm.state.value.printerFailed)
        assertEquals(PaperWidth.MM80, vm.state.value.paperWidth)
    }

    @Test
    fun reportsPrinterFailure() {
        printers.down = true
        vm.open()
        assertTrue(vm.state.value.printerFailed)
    }

    @Test
    fun reportsPrinterSearchFailure() {
        printers.findDown = true
        vm.open()
        assertTrue(vm.state.value.printerSearchFailed)
        assertEquals(false, vm.state.value.printerSearching)
    }

    @Test
    fun acceptsHostName() {
        var ok = false
        vm.enterServer("raspi.example.com", "8000") { ok = it }
        assertTrue(ok)
        assertEquals(ServerAddress("raspi.example.com", 8000), addresses.flow.value)
    }
}
