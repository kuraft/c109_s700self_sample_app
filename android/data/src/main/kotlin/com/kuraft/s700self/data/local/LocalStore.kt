package com.kuraft.s700self.data.local

import android.content.Context
import com.kuraft.s700self.domain.connection.ServerAddress
import com.kuraft.s700self.domain.connection.ServerAddressRepository
import com.kuraft.s700self.domain.product.ProductRepository
import com.kuraft.s700self.domain.settings.SettingsRepository
import com.kuraft.s700self.domain.transaction.TransactionRepository

class LocalStore(context: Context, defaultStoreName: String, defaultServer: ServerAddress?) {
    private val db = SelfRegisterDatabase.create(context)

    val products: ProductRepository = RoomProductRepository(db.products())
    val transactions: TransactionRepository = RoomTransactionRepository(db.transactions())
    val settings: SettingsRepository = PrefsSettingsRepository(context, defaultStoreName)
    val serverAddress: ServerAddressRepository = PrefsServerAddressRepository(context, defaultServer)
}
