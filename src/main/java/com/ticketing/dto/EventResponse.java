package com.ticketing.dto;

import com.ticketing.entity.Event;
import java.time.Instant;
import java.util.UUID;

public record EventResponse(UUID id, UUID ownerId, String title, String venue, Instant startsAt, Instant endsAt,
                            int capacity, int remainingSeats, boolean published, long version) {

    public static EventResponse from(Event event) {
        return new EventResponse(event.getId(), event.getOwnerId(), event.getTitle(), event.getVenue(),
                event.getStartsAt(), event.getEndsAt(), event.getCapacity(), event.getRemainingSeats(),
                event.isPublished(), event.getVersion());
    }
}
