import {
  DEFAULT_DEVICE_RESTRICTION_CONFIG,
  FinancingFeatureFlag,
  SharedDeviceRestrictionConfig,
} from './generatedRestrictionConfig';

/**
 * Actions that can NEVER be blocked by feature flags (safety invariant).
 */
export const UNBLOCKABLE_SAFETY_ACTIONS = ['UNLOCK', 'STOP_RING', 'RELEASE'] as const;
export type UnblockableSafetyAction = (typeof UNBLOCKABLE_SAFETY_ACTIONS)[number];

/**
 * DISABLE-ONLY boolean override resolver:
 * effective = sourceValue && overrideValue (if override is explicitly "false").
 * An env var can NEVER turn a flag ON when the central JSON config is false.
 */
export function resolveDisableOnlyFlag(
  envValue: string | undefined,
  sourceValue: boolean
): boolean {
  if (!sourceValue) return false;
  if (typeof envValue !== 'string') return sourceValue;
  const normalized = envValue.trim().toLowerCase();
  if (normalized === 'false' || normalized === '0' || normalized === 'off') {
    return false;
  }
  return sourceValue;
}

/**
 * Kept for backwards compatibility — delegates to disable-only enforcement.
 */
export function resolveBooleanFlag(
  envValue: string | undefined,
  fallback: boolean
): boolean {
  return resolveDisableOnlyFlag(envValue, fallback);
}

export function resolveDeviceRestrictionConfig(
  env: NodeJS.ProcessEnv = process.env,
  baseConfig: SharedDeviceRestrictionConfig = DEFAULT_DEVICE_RESTRICTION_CONFIG
): SharedDeviceRestrictionConfig {
  const realDeviceRestrictionsEnabled = resolveDisableOnlyFlag(
    env.REAL_DEVICE_RESTRICTIONS_ENABLED,
    baseConfig.realDeviceRestrictionsEnabled
  );
  // Policy safety gates are also strict (cannot be disabled via env override if JSON requires them)
  const requireDocumentedPlatformAuthorization =
    baseConfig.requireDocumentedPlatformAuthorization;
  const requireExplicitCustomerConsent = baseConfig.requireExplicitCustomerConsent;
  const emergencyAccessAlwaysAllowed = baseConfig.emergencyAccessAlwaysAllowed;

  return {
    realDeviceRestrictionsEnabled,
    requireDocumentedPlatformAuthorization,
    requireExplicitCustomerConsent,
    emergencyAccessAlwaysAllowed,
    providerMode: realDeviceRestrictionsEnabled ? baseConfig.providerMode : 'SIMULATED_ONLY',
    features: {
      lock: resolveDisableOnlyFlag(env.FLAG_LOCK, baseConfig.features.lock),
      location: resolveDisableOnlyFlag(env.FLAG_LOCATION, baseConfig.features.location),
      relocationAlert: resolveDisableOnlyFlag(
        env.FLAG_RELOCATION_ALERT,
        baseConfig.features.relocationAlert
      ),
      ring: resolveDisableOnlyFlag(env.FLAG_RING, baseConfig.features.ring),
      factoryResetBlock: resolveDisableOnlyFlag(
        env.FLAG_FACTORY_RESET_BLOCK,
        baseConfig.features.factoryResetBlock
      ),
      reminders: resolveDisableOnlyFlag(env.FLAG_REMINDERS, baseConfig.features.reminders),
    },
    policy: { ...baseConfig.policy },
  };
}

/**
 * A feature is enabled ONLY if BOTH the master flag AND its own flag are true.
 */
export function isFeatureEnabled(
  feature: FinancingFeatureFlag,
  config: SharedDeviceRestrictionConfig = resolveDeviceRestrictionConfig()
): boolean {
  return config.realDeviceRestrictionsEnabled && config.features[feature];
}

/**
 * Checks whether a command action is permitted under current flags.
 * Safety invariant: UNLOCK, STOP_RING, and RELEASE are NEVER blocked by flags.
 */
export function isCommandActionPermittedByFlags(
  action: string,
  config: SharedDeviceRestrictionConfig = resolveDeviceRestrictionConfig()
): boolean {
  if (
    action === 'UNLOCK' ||
    action === 'STOP_RING' ||
    action === 'RELEASE' ||
    action === 'CLEAR_FACTORY_RESET_BLOCK' ||
    action === 'STOP_LOCATION'
  ) {
    return true;
  }
  switch (action) {
    case 'REMIND':
    case 'NOTICE':
      return isFeatureEnabled('reminders', config);
    case 'RESTRICT_PARTIAL':
    case 'RESTRICT_FULL':
      return isFeatureEnabled('lock', config);
    case 'ENABLE_LOCATION':
      return isFeatureEnabled('location', config);
    case 'RELOCATION_ALERT':
      return isFeatureEnabled('relocationAlert', config);
    case 'RING':
      return isFeatureEnabled('ring', config);
    case 'BLOCK_FACTORY_RESET':
      return isFeatureEnabled('factoryResetBlock', config);
    default:
      return false;
  }
}

/**
 * Given currently active restrictions on a device, returns the lift actions required
 * whenever the master flag or any individual feature flag is turned OFF.
 */
export function computeRequiredLiftActions(
  activeRestrictions: readonly string[],
  config: SharedDeviceRestrictionConfig = resolveDeviceRestrictionConfig()
): Array<'UNLOCK' | 'STOP_LOCATION' | 'STOP_RING' | 'CLEAR_FACTORY_RESET_BLOCK'> {
  const lifts: Array<'UNLOCK' | 'STOP_LOCATION' | 'STOP_RING' | 'CLEAR_FACTORY_RESET_BLOCK'> = [];
  if (
    (activeRestrictions.includes('PARTIAL_LOCK') || activeRestrictions.includes('FULL_LOCK')) &&
    !isFeatureEnabled('lock', config)
  ) {
    lifts.push('UNLOCK');
  }
  if (activeRestrictions.includes('LOCATION_TRACKING') && !isFeatureEnabled('location', config)) {
    lifts.push('STOP_LOCATION');
  }
  if (activeRestrictions.includes('RINGING') && !isFeatureEnabled('ring', config)) {
    lifts.push('STOP_RING');
  }
  if (
    activeRestrictions.includes('FACTORY_RESET_BLOCK') &&
    !isFeatureEnabled('factoryResetBlock', config)
  ) {
    lifts.push('CLEAR_FACTORY_RESET_BLOCK');
  }
  return lifts;
}

export const DEVICE_RESTRICTION_CONFIG = resolveDeviceRestrictionConfig();
export const REAL_DEVICE_RESTRICTIONS_ENABLED =
  DEVICE_RESTRICTION_CONFIG.realDeviceRestrictionsEnabled;
export const REQUIRE_DOCUMENTED_PLATFORM_AUTHORIZATION =
  DEVICE_RESTRICTION_CONFIG.requireDocumentedPlatformAuthorization;
export const REQUIRE_EXPLICIT_CUSTOMER_CONSENT =
  DEVICE_RESTRICTION_CONFIG.requireExplicitCustomerConsent;
export const EMERGENCY_ACCESS_ALWAYS_ALLOWED =
  DEVICE_RESTRICTION_CONFIG.emergencyAccessAlwaysAllowed;
export const PROVIDER_MODE = DEVICE_RESTRICTION_CONFIG.providerMode;
