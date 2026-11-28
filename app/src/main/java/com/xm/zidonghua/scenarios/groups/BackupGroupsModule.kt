/* Copyright (C) 2026 Kevin Buzeau. Licensed under GPL-3.0-or-later. */
package com.xm.zidonghua.scenarios.groups

import com.xm.zidonghua.feature.backup.data.BackupGroupsStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class BackupGroupsModule {
    @Binds abstract fun backupGroupsStore(repository: ScenarioGroupingRepository): BackupGroupsStore
}
