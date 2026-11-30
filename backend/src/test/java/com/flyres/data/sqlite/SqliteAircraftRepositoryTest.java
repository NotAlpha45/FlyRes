package com.flyres.data.sqlite;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flyres.common.exception.DataAccessException;
import com.flyres.data.DatabaseManager;
import com.flyres.domain.flight.Aircraft;
import com.flyres.domain.flight.AircraftOverview;
import com.flyres.domain.flight.AircraftRequest;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Runs on the seeded fleet: C-FDAC (1), C-FKAC (2), C-GWSA (3), C-GWSB (4), C-FLFA (5, has the archived F8603). */
class SqliteAircraftRepositoryTest {

    private static final long WESTJET = 2;

    private DatabaseManager database;
    private SqliteAircraftRepository repository;

    @BeforeEach
    void setUp() {
        database = DatabaseManager.forTestingWithSeedData();
        repository = new SqliteAircraftRepository(database);
    }

    @AfterEach
    void tearDown() {
        database.close();
    }

    @Test
    void findAll_seededFleet_sortedByRegistrationWithAirlineAndLayout() {
        List<AircraftOverview> fleet = repository.findAll(LocalDateTime.now());

        assertEquals(List.of("C-FDAC", "C-FKAC", "C-FLFA", "C-GWSA", "C-GWSB"),
                fleet.stream().map(row -> row.aircraft().registration()).toList());
        Aircraft a220 = fleet.get(0).aircraft();
        assertEquals("Airbus A220-300", a220.model());
        assertEquals("AC", a220.airline().code());
        assertEquals(100, a220.capacity());
    }

    @Test
    void findAll_longAgo_countsOnlyScheduledFlights() {
        Map<String, Integer> upcoming = counts(repository.findAll(LocalDateTime.of(2000, 1, 1, 0, 0)));

        // C-FLFA flies F8601 and F8711; its third flight, F8603, is archived and not counted.
        assertEquals(2, upcoming.get("C-FLFA"));
        assertEquals(4, upcoming.get("C-FDAC"));
    }

    @Test
    void findAll_farFuture_countsNothingAsUpcoming() {
        Map<String, Integer> upcoming = counts(repository.findAll(LocalDateTime.of(2999, 1, 1, 0, 0)));

        assertTrue(upcoming.values().stream().allMatch(count -> count == 0));
    }

    @Test
    void insert_newAircraft_returnsItWithIdAndAirline() {
        Aircraft saved = repository.insert(new AircraftRequest(WESTJET, "C-GABC", "Boeing 737-700", 22, 6));

        assertTrue(saved.id() > 5);
        assertEquals("WestJet", saved.airline().name());
        assertEquals(132, saved.capacity());
        assertEquals(saved, repository.findById(saved.id()).orElseThrow());
    }

    @Test
    void insert_duplicateRegistration_throwsDataAccessException() {
        assertThrows(DataAccessException.class,
                () -> repository.insert(new AircraftRequest(WESTJET, "C-FDAC", "Copy", 10, 4)));
    }

    @Test
    void update_existingAircraft_replacesEveryField() {
        Aircraft updated = repository.update(1, new AircraftRequest(WESTJET, "C-FDAD", "Airbus A220-100", 21, 5));

        assertEquals("C-FDAD", updated.registration());
        assertEquals("Airbus A220-100", updated.model());
        assertEquals(105, updated.capacity());
        assertEquals("WS", updated.airline().code());
    }

    @Test
    void existsByRegistration_withAndWithoutExclusion() {
        assertTrue(repository.existsByRegistration("C-FDAC", null));
        assertTrue(repository.existsByRegistration("C-FDAC", 2L));
        assertFalse(repository.existsByRegistration("C-FDAC", 1L));
        assertFalse(repository.existsByRegistration("C-NEW1", null));
    }

    @Test
    void hasFlights_seededAndNewAircraft() {
        Aircraft fresh = repository.insert(new AircraftRequest(WESTJET, "C-GABC", "Boeing 737-700", 22, 6));

        assertTrue(repository.hasFlights(1));
        assertTrue(repository.hasFlights(5));
        assertFalse(repository.hasFlights(fresh.id()));
    }

    @Test
    void findById_unknownId_returnsEmpty() {
        assertTrue(repository.findById(999).isEmpty());
    }

    private static Map<String, Integer> counts(List<AircraftOverview> fleet) {
        return fleet.stream().collect(Collectors.toMap(row -> row.aircraft().registration(),
                AircraftOverview::upcomingFlightCount));
    }
}
