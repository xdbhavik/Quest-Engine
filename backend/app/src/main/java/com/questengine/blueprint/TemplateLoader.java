package com.questengine.blueprint;

import com.questengine.identity.SystemAccount;
import com.questengine.shared.config.QuestEngineProperties;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

/**
 * Loads the approved templates at startup, after Flyway and before the instance reports that it is ready (tasks 1.5.6
 * and 1.5.7). Versions are loaded from 1 upward and stop at the first that is not approved or not valid. A template that
 * cannot be loaded is logged and leaves what was loaded before; it does not stop the others. A database failure stops
 * startup.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
class TemplateLoader implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(TemplateLoader.class);
    private static final String NAME_TAKEN = "catalog_names_name_key_key";

    private final TemplateSource source;
    private final TemplateRules rules;
    private final TemplatePublisher publisher;
    private final SystemAccount systemAccount;
    private final String location;

    TemplateLoader(TemplateSource source, TemplateRules rules, TemplatePublisher publisher,
            SystemAccount systemAccount, QuestEngineProperties properties) {
        this.source = source;
        this.rules = rules;
        this.publisher = publisher;
        this.systemAccount = systemAccount;
        this.location = properties.catalog().location();
    }

    @Override
    public void run(ApplicationArguments arguments) {
        load(location);
    }

    /** Safe to run again, and on several instances at once. */
    void load(String from) {
        systemAccount.ensure();
        List<TemplateSource.Folder> folders = source.discover(from);
        log.info("Catalog location {}: {} template folder(s) found", from, folders.size());
        folders.forEach(this::load);
    }

    private void load(TemplateSource.Folder folder) {
        String name = folder.name();
        if (!TemplateRules.NAME.matcher(name).matches()) {
            log.error("Catalog folder {} was not loaded: its name must be lowercase letters, digits and hyphens, "
                    + "at most 40", name);
            return;
        }
        folder.unknown().forEach(file -> log.error("Catalog file {}/{} was ignored: templates are named v<n>.json "
                + "and approvals v<n>.approval.json", name, file));
        int last = 0;
        while (folder.versions().containsKey(last + 1) && folder.versions().get(last + 1).template() != null) {
            last++;
        }
        if (!folder.versions().isEmpty() && folder.versions().lastKey() > last) {
            log.error("Catalog template {}/v{}.json is missing, so no later version was loaded", name, last + 1);
        }
        for (int version = 1; version <= last; version++) {
            if (!load(name, version, folder.versions().get(version))) {
                return;
            }
        }
    }

    /** @return whether the next version may be loaded */
    private boolean load(String folder, int version, TemplateSource.Version files) {
        String path = folder + "/v" + version + ".json";
        try {
            byte[] template = TemplateSource.read(files.template(), TemplateFile.MAX_BYTES);
            String hash = TemplateApproval.hash(template);
            Optional<String> loaded = publisher.loadedHash(folder, version);
            if (loaded.isPresent()) {
                TemplatePublisher.requireUnchanged(loaded.get(), hash);
                return true;
            }
            if (files.approval() == null) {
                log.info("Catalog template {} is not approved yet, so it was not loaded", path);
                return false;
            }
            TemplateApproval approval = approval(folder, version, files);
            if (!approval.sha256().equals(hash)) {
                throw new TemplateException("it was changed after it was approved");
            }
            TemplateRules.Checked checked = rules.check(TemplateFile.parse(template), folder, version);
            if (publisher.publish(folder, version, hash, approval, checked)) {
                log.info("Loaded catalog template {}, approved by {}", path, approval.approvedBy());
            }
            return true;
        } catch (TemplateException ex) {
            log.error("Catalog template {} was not loaded: {}", path, ex.getMessage());
        } catch (DuplicateKeyException ex) {
            if (!String.valueOf(ex.getMessage()).contains(NAME_TAKEN)) {
                throw ex;
            }
            log.error("Catalog template {} was not loaded: another template has its goal or one of its aliases", path);
        }
        return false;
    }

    private static TemplateApproval approval(String folder, int version, TemplateSource.Version files) {
        try {
            return TemplateApproval.parse(TemplateSource.read(files.approval(), TemplateApproval.MAX_BYTES));
        } catch (TemplateException ex) {
            throw new TemplateException("its approval " + folder + "/v" + version + ".approval.json is not usable: "
                    + ex.getMessage());
        }
    }
}
