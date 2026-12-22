-- Outbox rows written by earlier versions keep only the event payload in the
-- payload column; the publisher used to build the envelope at send time.
-- The publisher now sends the stored JSON as-is, so wrap legacy pending rows
-- into the same envelope the typed OrderCreatedEvent produces.
UPDATE outbox_events
SET payload = jsonb_build_object(
        'eventId', id::text,
        'eventType', event_type,
        'aggregateType', aggregate_type,
        'aggregateId', aggregate_id::text,
        'createdAt', to_char(created_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'),
        'payload', payload
    )
WHERE published_at IS NULL
  AND NOT (payload ? 'eventId');
