package com.example.order.outbox;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface OutboxDeadLetterRepository extends JpaRepository<OutboxDeadLetterEntity, UUID> {
}
