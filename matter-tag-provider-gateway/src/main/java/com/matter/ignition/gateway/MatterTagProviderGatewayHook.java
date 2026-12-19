package com.matter.ignition.gateway;

import java.util.List;

import com.inductiveautomation.ignition.common.BundleUtil;
import com.inductiveautomation.ignition.common.licensing.LicenseState;
import com.inductiveautomation.ignition.common.script.ScriptManager;
import com.inductiveautomation.ignition.gateway.config.ExtensionPoint;
import com.inductiveautomation.ignition.gateway.model.AbstractGatewayModuleHook;
import com.inductiveautomation.ignition.gateway.model.GatewayContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Gateway hook: registers the Matter tag provider type and {@code system.matter.legacy.*}. Not a free
 * module but Maker compatible: providers run on Maker, or while activated or in trial (see
 * {@link LicenseGate}).
 */
public class MatterTagProviderGatewayHook extends AbstractGatewayModuleHook {

    static final String MODULE_ID = "com.kyvislabs.matter.ignition.matter-tag-provider";

    private Logger logger;
    /** Whether the license currently lets the module run. Guarded by {@code this}. */
    private boolean running;

    @Override
    public void setup(GatewayContext context) {
        this.logger = LoggerFactory.getLogger(getClass());
    }

    @Override
    public void startup(LicenseState activationState) {
        BundleUtil.get().addBundle(MatterTagProviderSettings.class);
        // The tag provider list renders TagProviderTypes.<typeId>.Display/.Description; without
        // this bundle the gateway shows the raw key instead of a name.
        BundleUtil.get().addBundle(
                "TagProviderTypes",
                getClass().getClassLoader(),
                "com/matter/ignition/gateway/TagProviderTypes");
        logger.info("Matter Tag Provider module started.");
        applyLicense(activationState);
    }

    @Override
    public void notifyLicenseStateChanged(LicenseState licenseState) {
        super.notifyLicenseStateChanged(licenseState);
        applyLicense(licenseState);
    }

    /** Runs or stops every provider for the license (see {@link LicenseGate}). */
    private synchronized void applyLicense(LicenseState state) {
        boolean allowed = LicenseGate.allows(state);
        String what = LicenseGate.describe(state);
        LicenseGate.setLicensed(allowed);
        if (allowed && !running) {
            logger.info("Licensed ({}): Matter providers running.", what);
        } else if (!allowed && running) {
            logger.warn("Not licensed ({}): stopping Matter providers. {}", what, LicenseGate.STOPPED);
        } else if (!allowed) {
            logger.warn("Not licensed ({}): Matter providers will not connect. {}", what, LicenseGate.STOPPED);
        }
        running = allowed;
        for (MatterTagProvider p : MatterProviderRegistry.all()) {
            p.licenseChanged(allowed);
        }
    }

    @Override
    public synchronized void shutdown() {
        running = false;
        LicenseGate.reset();
        BundleUtil.get().removeBundle(MatterTagProviderSettings.class);
        BundleUtil.get().removeBundle("TagProviderTypes");
        logger.info("Matter Tag Provider module stopped.");
    }

    /**
     * Exposes {@code system.matter.legacy.*} in gateway scope — Perspective, gateway event scripts and tag
     * event scripts. Commissioning and node management have no natural tag representation, so they
     * live here; the per-node command tags cover the common operations for operators.
     */
    @Override
    public void initializeScriptManager(ScriptManager manager) {
        super.initializeScriptManager(manager);
        manager.addScriptModule("system.matter.legacy", new MatterScriptModule());
    }

    @Override
    public List<? extends ExtensionPoint<?>> getExtensionPoints() {
        return List.of(new MatterTagProviderExtensionPoint());
    }

    @Override
    public boolean isFreeModule() {
        return false;
    }

    @Override
    public boolean isMakerEditionCompatible() {
        return true;
    }
}
