package com.example.order.catalog;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ProductCatalog {

    List<CatalogProduct> findByIds(Collection<UUID> productIds);
}
