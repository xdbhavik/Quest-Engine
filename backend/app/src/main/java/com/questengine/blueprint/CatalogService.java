package com.questengine.blueprint;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class CatalogService {

    private final CatalogRepository catalog;

    CatalogService(CatalogRepository catalog) {
        this.catalog = catalog;
    }

    /** Everything listed, without paging: the entries are the few goals curated by hand. */
    @Transactional(readOnly = true)
    CatalogResponse list() {
        return new CatalogResponse(catalog.active());
    }
}
