package com.matter.ignition.gateway;

import com.inductiveautomation.ignition.common.licensing.LicenseMode;
import com.inductiveautomation.ignition.common.licensing.LicenseState;
import com.inductiveautomation.ignition.common.model.PlatformEdition;

/**
 * Whether the module may run. It is not a free module: on Standard, Edge and Cloud it runs while
 * activated or during the gateway's trial, and stops when the trial expires or the license is
 * invalid. Maker Edition needs no license.
 *
 * <p>The hook sets {@link #setLicensed}; providers read {@link #licensed()} when they start, and the
 * hook pauses or resumes running providers when the state changes.
 */
final class LicenseGate {

    static final String STOPPED = "Matter Tag Provider module is not licensed: activate a license or reset the trial.";

    /** False until the hook has evaluated the license; a provider started before that waits for it. */
    private static volatile boolean licensed;

    /** True once the hook has evaluated the license since the module started. */
    private static volatile boolean evaluated;

    private LicenseGate() {
    }

    static boolean licensed() {
        return licensed;
    }

    static boolean evaluated() {
        return evaluated;
    }

    static void setLicensed(boolean allowed) {
        licensed = allowed;
        evaluated = true;
    }

    /** Back to "not yet evaluated", for module shutdown. */
    static void reset() {
        licensed = false;
        evaluated = false;
    }

    static boolean allows(LicenseState state) {
        return allows(state, PlatformEdition.isMaker());
    }

    static boolean allows(LicenseState state, boolean maker) {
        if (maker) {
            return true;
        }
        if (state == null || state.getLicenseMode() == null) {
            return false;
        }
        return switch (state.getLicenseMode()) {
            case Activated, Free -> true;
            case Trial -> !state.isTrialExpired();
            case Invalid -> false;
        };
    }

    static String describe(LicenseState state) {
        return describe(state, PlatformEdition.isMaker());
    }

    static String describe(LicenseState state, boolean maker) {
        if (maker) {
            return "Maker Edition";
        }
        if (state == null || state.getLicenseMode() == null) {
            return "no license state";
        }
        LicenseMode mode = state.getLicenseMode();
        return mode == LicenseMode.Trial && state.isTrialExpired() ? "trial expired" : mode.toString();
    }
}
