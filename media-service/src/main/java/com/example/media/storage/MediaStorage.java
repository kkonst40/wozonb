package com.example.media.storage;

import java.time.Instant;
import java.util.List;

public interface MediaStorage {

    void ensureBucket();

    void put(String objectKey, byte[] content, String contentType);

    byte[] get(String objectKey);

    void delete(String objectKey);

    List<StoredObject> listObjects();

    record StoredObject(String key, Instant lastModified) {
    }
}
