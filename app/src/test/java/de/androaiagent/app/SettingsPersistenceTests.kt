package de.androaiagent.app

import de.androaiagent.app.core.config.SettingsSchema
import org.junit.Assert.*
import org.junit.Test

class SettingsPersistenceTests {

    @Test
    fun migrationInitializesMissingDefaultsOnly() {
        // Fresh install (version 0, no keys): schema stamp + nextcloud default.
        val plan = SettingsSchema.migrationKeysToInitialize(0, emptySet())
        assertTrue(SettingsSchema.KEY_SCHEMA_VERSION in plan)
        assertTrue("nextcloudBasePath" in plan)
        // No encrypted secret may ever be initialised/touched by a migration.
        assertTrue(plan.none { it in SettingsSchema.ENCRYPTED_KEYS })
    }

    @Test
    fun migrationPreservesExistingKeysAndSecrets() {
        val present = setOf(
            SettingsSchema.KEY_SCHEMA_VERSION, "apiKeyEncrypted", "hfTokenEncrypted",
            "nextcloudAppPasswordEncrypted", "spotifyTokensEncrypted", "nextcloudBasePath"
        )
        // Already current: nothing to do.
        assertTrue(SettingsSchema.migrationKeysToInitialize(SettingsSchema.CURRENT_VERSION, present).isEmpty())
        // Old version but keys present: only the stamp is missing work, secrets untouched.
        val plan = SettingsSchema.migrationKeysToInitialize(1, present)
        assertTrue(plan.none { it in SettingsSchema.ENCRYPTED_KEYS })
        assertTrue("apiKeyEncrypted" !in plan && "spotifyTokensEncrypted" !in plan)
    }

    @Test
    fun migrationNeverRewritesSecretsWhenVersionMissing() {
        // Old install that already has an API key: plan must not contain it.
        val plan = SettingsSchema.migrationKeysToInitialize(
            0, setOf("apiKeyEncrypted", "baseUrl", "nextcloudBasePath")
        )
        assertFalse("apiKeyEncrypted" in plan)
        assertTrue(SettingsSchema.KEY_SCHEMA_VERSION in plan)
    }
}
