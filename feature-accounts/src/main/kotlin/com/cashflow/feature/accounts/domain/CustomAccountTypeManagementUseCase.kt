package com.cashflow.feature.accounts.domain

import com.cashflow.core.error.AppError
import com.cashflow.core.error.AppResult
import com.cashflow.core.model.AccountGroup
import com.cashflow.core.model.AssetLiabilityKind
import com.cashflow.core.model.CustomAccountType
import com.cashflow.core.repository.CustomAccountTypeRepository
import com.cashflow.core.time.WallClock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class CustomAccountTypeInput(
    val name: String,
    val accountGroup: AccountGroup = AccountGroup.CUSTOM,
    val assetLiabilityKind: AssetLiabilityKind = AssetLiabilityKind.ASSET,
    val isPaymentSourceEligible: Boolean = false,
    val iconKey: String = "custom",
    val colorToken: String = "teal",
    val parentTypeId: String? = null,
)

/**
 * User-created account types stay separate from system [com.cashflow.core.model.AccountType] values.
 * Archive (never hard-delete when linked) preserves historical account relationships.
 */
@Singleton
class CustomAccountTypeManagementUseCase @Inject constructor(
    private val repository: CustomAccountTypeRepository,
    private val wallClock: WallClock,
) {
    suspend fun create(input: CustomAccountTypeInput): AppResult<CustomAccountType> {
        val cleanName = input.name.trim()
        if (cleanName.length < 2) {
            return AppResult.Failure(
                AppError.ValidationError("INVALID_NAME", "Type name must be at least 2 characters"),
            )
        }
        val duplicate = repository.findByName(cleanName)
        if (duplicate != null && !duplicate.isArchived) {
            return AppResult.Failure(
                AppError.ValidationError("DUPLICATE_TYPE", "A type named \"$cleanName\" already exists"),
            )
        }
        val now = wallClock.nowEpochMs()
        val created = if (duplicate != null && duplicate.isArchived) {
            duplicate.copy(
                name = cleanName,
                accountGroup = input.accountGroup,
                assetLiabilityKind = input.assetLiabilityKind,
                isPaymentSourceEligible = input.isPaymentSourceEligible,
                iconKey = input.iconKey.trim().ifBlank { "custom" },
                colorToken = input.colorToken.trim().ifBlank { "teal" },
                parentTypeId = input.parentTypeId,
                isArchived = false,
                updatedAtEpochMs = now,
            )
        } else {
            CustomAccountType(
                id = "catype_${UUID.randomUUID().toString().take(12)}",
                name = cleanName,
                accountGroup = input.accountGroup,
                assetLiabilityKind = input.assetLiabilityKind,
                isPaymentSourceEligible = input.isPaymentSourceEligible,
                iconKey = input.iconKey.trim().ifBlank { "custom" },
                colorToken = input.colorToken.trim().ifBlank { "teal" },
                parentTypeId = input.parentTypeId,
                isSystemDefault = false,
                isArchived = false,
                sortOrder = 100,
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            )
        }
        repository.upsert(created)
        return AppResult.Success(created)
    }

    suspend fun rename(id: String, newName: String): AppResult<CustomAccountType> {
        val existing = repository.getById(id)
            ?: return AppResult.Failure(AppError.NotFound("Custom account type not found"))
        if (existing.isSystemDefault) {
            return AppResult.Failure(
                AppError.ValidationError("SYSTEM_TYPE", "Built-in types cannot be renamed"),
            )
        }
        val cleanName = newName.trim()
        if (cleanName.length < 2) {
            return AppResult.Failure(
                AppError.ValidationError("INVALID_NAME", "Type name must be at least 2 characters"),
            )
        }
        val clash = repository.findByName(cleanName)
        if (clash != null && clash.id != id && !clash.isArchived) {
            return AppResult.Failure(
                AppError.ValidationError("DUPLICATE_TYPE", "A type named \"$cleanName\" already exists"),
            )
        }
        val updated = existing.copy(
            name = cleanName,
            updatedAtEpochMs = wallClock.nowEpochMs(),
        )
        repository.upsert(updated)
        return AppResult.Success(updated)
    }

    suspend fun archive(id: String): AppResult<Unit> {
        val existing = repository.getById(id)
            ?: return AppResult.Failure(AppError.NotFound("Custom account type not found"))
        if (existing.isSystemDefault) {
            return AppResult.Failure(
                AppError.ValidationError("SYSTEM_TYPE", "Built-in types cannot be archived"),
            )
        }
        repository.setArchived(id, archived = true, updatedAtEpochMs = wallClock.nowEpochMs())
        return AppResult.Success(Unit)
    }

    suspend fun restore(id: String): AppResult<Unit> {
        val existing = repository.getById(id)
            ?: return AppResult.Failure(AppError.NotFound("Custom account type not found"))
        val clash = repository.findByName(existing.name)
        if (clash != null && clash.id != id && !clash.isArchived) {
            return AppResult.Failure(
                AppError.ValidationError("DUPLICATE_TYPE", "An active type named \"${existing.name}\" already exists"),
            )
        }
        repository.setArchived(id, archived = false, updatedAtEpochMs = wallClock.nowEpochMs())
        return AppResult.Success(Unit)
    }

    suspend fun setPaymentSourceEligible(id: String, eligible: Boolean): AppResult<CustomAccountType> {
        val existing = repository.getById(id)
            ?: return AppResult.Failure(AppError.NotFound("Custom account type not found"))
        val updated = existing.copy(
            isPaymentSourceEligible = eligible,
            updatedAtEpochMs = wallClock.nowEpochMs(),
        )
        repository.upsert(updated)
        return AppResult.Success(updated)
    }
}
