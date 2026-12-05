package com.ticketing.controller;

import com.ticketing.dto.EventRequest;
import com.ticketing.dto.EventResponse;
import com.ticketing.entity.Event;
import com.ticketing.security.CurrentUser;
import com.ticketing.service.EventService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/events")
@Tag(name = "Events")
public class EventController {

    private final EventService eventService;

    public EventController(EventService eventService) {
        this.eventService = eventService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create an event as a draft (organizer, admin)")
    public EventResponse create(@Valid @RequestBody EventRequest request, @AuthenticationPrincipal Jwt jwt) {
        return EventResponse.from(eventService.create(request, CurrentUser.from(jwt)));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update an event (owner, admin)")
    public EventResponse update(@PathVariable UUID id, @Valid @RequestBody EventRequest request,
                                @AuthenticationPrincipal Jwt jwt) {
        return EventResponse.from(eventService.update(id, request, CurrentUser.from(jwt)));
    }

    @PostMapping("/{id}/publish")
    @Operation(summary = "Publish a draft event (owner, admin)")
    public EventResponse publish(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return EventResponse.from(eventService.publish(id, CurrentUser.from(jwt)));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get one event")
    public EventResponse get(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return EventResponse.from(eventService.get(id, CurrentUser.from(jwt)));
    }

    @GetMapping
    @Operation(summary = "List events, optionally of one owner. Drafts are only shown to their owner and admins")
    public List<EventResponse> list(@RequestParam(required = false) UUID ownerId,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "20") int size,
                                    @AuthenticationPrincipal Jwt jwt) {
        return toResponse(eventService.list(ownerId, CurrentUser.from(jwt), pageable(page, size)));
    }

    @GetMapping("/public")
    @SecurityRequirements
    @Operation(summary = "Search published events, no login needed",
            description = "from and to are ISO-8601 instants compared with the start time. q searches title and venue.")
    public List<EventResponse> searchPublished(@RequestParam(required = false) Instant from,
                                               @RequestParam(required = false) Instant to,
                                               @RequestParam(required = false) String q,
                                               @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "20") int size) {
        return toResponse(eventService.searchPublished(from, to, q, pageable(page, size)));
    }

    private Pageable pageable(int page, int size) {
        int safePage = Math.min(Math.max(page, 0), 10_000);
        int safeSize = Math.min(Math.max(size, 1), 100);
        return PageRequest.of(safePage, safeSize, Sort.by("startsAt", "id"));
    }

    private List<EventResponse> toResponse(List<Event> events) {
        return events.stream().map(EventResponse::from).toList();
    }
}
