package com.ticketing.repository;

import com.ticketing.entity.Event;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface EventRepository extends JpaRepository<Event, UUID> {

    List<Event> findByOwnerId(UUID ownerId, Pageable pageable);

    List<Event> findByOwnerIdAndPublishedTrue(UUID ownerId, Pageable pageable);

    @Query("select e from Event e where e.published = true or e.ownerId = :userId")
    List<Event> findVisibleTo(@Param("userId") UUID userId, Pageable pageable);

    @Query("""
            select e from Event e
             where e.published = true
               and e.startsAt >= :from
               and e.startsAt <= :to
               and (lower(e.title) like :q or lower(e.venue) like :q)
            """)
    List<Event> searchPublished(@Param("from") Instant from, @Param("to") Instant to, @Param("q") String q,
                                Pageable pageable);

    @Modifying
    @Query(value = """
            update events
               set reserved_seats = reserved_seats + :seats
             where id = :eventId
               and reserved_seats + :seats <= capacity
            """, nativeQuery = true)
    int reserveSeats(@Param("eventId") UUID eventId, @Param("seats") int seats);

    @Modifying
    @Query(value = "update events set reserved_seats = reserved_seats - :seats where id = :eventId",
            nativeQuery = true)
    int releaseSeats(@Param("eventId") UUID eventId, @Param("seats") int seats);
}
