package com.financecontroller.core.database.di

import android.content.Context
import androidx.room.Room
import com.financecontroller.core.database.FinanceDatabase
import com.financecontroller.core.database.SeedData
import com.financecontroller.core.database.dao.AnnotationDao
import com.financecontroller.core.database.dao.DebtDao
import com.financecontroller.core.database.dao.LoanDao
import com.financecontroller.core.database.dao.LoanRepaymentDao
import com.financecontroller.core.database.dao.IncomeScheduleDao
import com.financecontroller.core.database.dao.ObligationDao
import com.financecontroller.core.database.dao.TransactionDao
import com.financecontroller.core.database.dao.CategoryDao
import com.financecontroller.core.database.dao.AccountDao
import com.financecontroller.core.database.security.DatabasePassphraseProvider
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context,
        passphraseProvider: DatabasePassphraseProvider,
    ): FinanceDatabase {
        System.loadLibrary("sqlcipher")
        return Room.databaseBuilder(context, FinanceDatabase::class.java, FinanceDatabase.NAME)
            .openHelperFactory(SupportOpenHelperFactory(passphraseProvider.passphrase()))
            .addMigrations(SeedData.migration1to2(context), SeedData.MIGRATION_2_3, SeedData.MIGRATION_3_4, SeedData.MIGRATION_4_5, SeedData.MIGRATION_5_6, SeedData.MIGRATION_6_7)
            .addCallback(SeedData(context))
            .build()
    }

    @Provides
    fun accountDao(db: FinanceDatabase): AccountDao = db.accountDao()

    @Provides
    fun categoryDao(db: FinanceDatabase): CategoryDao = db.categoryDao()

    @Provides
    fun transactionDao(db: FinanceDatabase): TransactionDao = db.transactionDao()

    @Provides
    fun obligationDao(db: FinanceDatabase): ObligationDao = db.obligationDao()

    @Provides
    fun incomeScheduleDao(db: FinanceDatabase): IncomeScheduleDao = db.incomeScheduleDao()

    @Provides
    fun debtDao(db: FinanceDatabase): DebtDao = db.debtDao()

    @Provides
    fun loanDao(db: FinanceDatabase): LoanDao = db.loanDao()

    @Provides
    fun loanRepaymentDao(db: FinanceDatabase): LoanRepaymentDao = db.loanRepaymentDao()

    @Provides
    fun annotationDao(db: FinanceDatabase): AnnotationDao = db.annotationDao()

}
