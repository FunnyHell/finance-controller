package com.financecontroller.core.data.di

import com.financecontroller.core.data.repository.AccountRepositoryImpl
import com.financecontroller.core.data.repository.AnnotationRepositoryImpl
import com.financecontroller.core.data.repository.CategoryRepositoryImpl
import com.financecontroller.core.data.repository.DebtRepositoryImpl
import com.financecontroller.core.data.repository.IncomeScheduleRepositoryImpl
import com.financecontroller.core.data.repository.ObligationRepositoryImpl
import com.financecontroller.core.data.repository.SettingsRepositoryImpl
import com.financecontroller.core.data.repository.StudentRepositoryImpl
import com.financecontroller.core.data.repository.TransactionRepositoryImpl
import com.financecontroller.core.data.sync.LocalHlcSource
import com.financecontroller.core.data.sync.RoomSyncStore
import com.financecontroller.core.domain.repository.AccountRepository
import com.financecontroller.core.domain.repository.AnnotationRepository
import com.financecontroller.core.domain.repository.CategoryRepository
import com.financecontroller.core.domain.repository.DebtRepository
import com.financecontroller.core.domain.repository.IncomeScheduleRepository
import com.financecontroller.core.domain.repository.ObligationRepository
import com.financecontroller.core.domain.repository.SettingsRepository
import com.financecontroller.core.domain.repository.StudentRepository
import com.financecontroller.core.domain.repository.TransactionRepository
import com.financecontroller.core.domain.sync.HlcSource
import com.financecontroller.core.domain.sync.SyncStore
import com.financecontroller.core.domain.util.SystemTimeProvider
import com.financecontroller.core.domain.util.TimeProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class DataModule {
    @Binds abstract fun accounts(impl: AccountRepositoryImpl): AccountRepository
    @Binds abstract fun categories(impl: CategoryRepositoryImpl): CategoryRepository
    @Binds abstract fun transactions(impl: TransactionRepositoryImpl): TransactionRepository
    @Binds abstract fun obligations(impl: ObligationRepositoryImpl): ObligationRepository
    @Binds abstract fun incomes(impl: IncomeScheduleRepositoryImpl): IncomeScheduleRepository
    @Binds abstract fun debts(impl: DebtRepositoryImpl): DebtRepository
    @Binds abstract fun students(impl: StudentRepositoryImpl): StudentRepository
    @Binds abstract fun annotations(impl: AnnotationRepositoryImpl): AnnotationRepository
    @Binds abstract fun settings(impl: SettingsRepositoryImpl): SettingsRepository
    @Binds abstract fun hlc(impl: LocalHlcSource): HlcSource
    @Binds abstract fun syncStore(impl: RoomSyncStore): SyncStore
    @Binds abstract fun time(impl: SystemTimeProvider): TimeProvider
}
