package com.example.media.storage;

import com.example.media.application.MediaErrors;
import com.example.media.config.MediaProperties;
import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.ListObjectsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.Result;
import io.minio.messages.Item;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

@Component
public class MinioMediaStorage implements MediaStorage {

    private final MinioClient client;
    private final String bucket;

    public MinioMediaStorage(MediaProperties properties) {
        MediaProperties.Minio minio = properties.minio();
        if (minio == null
                || minio.endpoint() == null || minio.endpoint().isBlank()
                || minio.bucket() == null || minio.bucket().isBlank()) {
            throw new IllegalStateException("MinIO endpoint and bucket must be configured");
        }
        this.client = MinioClient.builder()
                .endpoint(minio.endpoint().trim())
                .credentials(minio.accessKey(), minio.secretKey())
                .build();
        this.bucket = minio.bucket().trim();
    }

    @PostConstruct
    void init() {
        ensureBucket();
    }

    @Override
    public void ensureBucket() {
        try {
            boolean exists = client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build());
            if (!exists) {
                client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
            }
        } catch (Exception exception) {
            throw new MediaErrors.StorageUnavailable(
                    "Could not initialize media storage bucket",
                    exception
            );
        }
    }

    @Override
    public void put(String objectKey, byte[] content, String contentType) {
        try (InputStream stream = new ByteArrayInputStream(content)) {
            client.putObject(
                    PutObjectArgs.builder()
                            .bucket(bucket)
                            .object(objectKey)
                            .stream(stream, (long) content.length, -1L)
                            .contentType(contentType)
                            .build()
            );
        } catch (Exception exception) {
            throw new MediaErrors.StorageUnavailable(
                    "Could not store media object",
                    exception
            );
        }
    }

    @Override
    public byte[] get(String objectKey) {
        try (InputStream stream = client.getObject(
                GetObjectArgs.builder().bucket(bucket).object(objectKey).build()
        )) {
            return stream.readAllBytes();
        } catch (Exception exception) {
            throw new MediaErrors.StorageUnavailable(
                    "Could not read media object",
                    exception
            );
        }
    }

    @Override
    public void delete(String objectKey) {
        try {
            client.removeObject(
                    RemoveObjectArgs.builder().bucket(bucket).object(objectKey).build()
            );
        } catch (Exception exception) {
            throw new MediaErrors.StorageUnavailable(
                    "Could not delete media object",
                    exception
            );
        }
    }

    @Override
    public List<StoredObject> listObjects() {
        try {
            List<StoredObject> objects = new ArrayList<>();
            for (Result<Item> result : client.listObjects(
                    ListObjectsArgs.builder().bucket(bucket).recursive(true).build()
            )) {
                Item item = result.get();
                if (item.isDir()
                        || item.objectName() == null
                        || item.lastModified() == null) {
                    continue;
                }
                objects.add(new StoredObject(
                        item.objectName(),
                        item.lastModified().toInstant()
                ));
            }
            return objects;
        } catch (Exception exception) {
            throw new MediaErrors.StorageUnavailable(
                    "Could not list media objects",
                    exception
            );
        }
    }
}
