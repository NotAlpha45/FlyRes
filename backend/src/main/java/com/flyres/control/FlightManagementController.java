package com.flyres.control;

import com.flyres.common.exception.NotFoundException;
import com.flyres.common.validation.ValidationErrors;
import com.flyres.domain.flight.Aircraft;
import com.flyres.domain.flight.AircraftOverview;
import com.flyres.domain.flight.AircraftRequest;
import com.flyres.domain.flight.Airline;
import com.flyres.domain.user.Role;
import com.flyres.domain.user.User;
import com.flyres.repository.AircraftRepository;
import com.flyres.repository.AirlineRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * &lt;&lt;control&gt;&gt; Flight management for administrators: the fleet (aircraft) now; routes and flights
 * follow in FLY-18 and FLY-19. Every method is for {@code ADMIN}s only.
 */
public final class FlightManagementController {

    /** Field names of the aircraft form. */
    public static final String AIRLINE_ID = "airlineId";
    public static final String REGISTRATION = "registration";
    public static final String MODEL = "model";
    public static final String SEAT_ROWS = "seatRows";
    public static final String SEATS_PER_ROW = "seatsPerRow";

    /** Same limits as the schema's CHECK constraints on {@code aircraft}. */
    public static final int MAX_SEAT_ROWS = 60;
    public static final int MAX_SEATS_PER_ROW = 10;
    public static final int MODEL_MAX_LENGTH = 60;

    public static final String AIRCRAFT_NOT_FOUND = "This aircraft was not found.";

    /** A nationality prefix of 1–2 characters, a dash, then 3–5 characters: {@code C-FDAC}, {@code N-12345}. */
    private static final Pattern REGISTRATION_PATTERN = Pattern.compile("^[A-Z0-9]{1,2}-[A-Z0-9]{3,5}$");

    private final AircraftRepository aircraft;
    private final AirlineRepository airlines;
    private final Clock clock;

    public FlightManagementController(AircraftRepository aircraft, AirlineRepository airlines, Clock clock) {
        this.aircraft = Objects.requireNonNull(aircraft);
        this.airlines = Objects.requireNonNull(airlines);
        this.clock = Objects.requireNonNull(clock);
    }

    /** The whole fleet, sorted by registration, each with its number of upcoming scheduled flights. */
    public List<AircraftOverview> listAircraft(User actor) {
        Access.require(actor, "manage aircraft", Role.ADMIN);
        return aircraft.findAll(LocalDateTime.now(clock));
    }

    /** Every airline, for the aircraft form's airline picker. */
    public List<Airline> listAirlines(User actor) {
        Access.require(actor, "manage aircraft", Role.ADMIN);
        return airlines.findAll();
    }

    /** Adds an aircraft to the fleet; the registration is stored upper-case and must be unique. */
    public Aircraft addAircraft(User actor, AircraftRequest request) {
        Access.require(actor, "manage aircraft", Role.ADMIN);
        AircraftRequest valid = validate(request, null);
        return aircraft.insert(valid);
    }

    /**
     * Changes an aircraft's registration, model, layout or airline. The airline is fixed once the aircraft has
     * any flight; a new layout applies only to flights created afterwards.
     */
    public Aircraft updateAircraft(User actor, long aircraftId, AircraftRequest request) {
        Access.require(actor, "manage aircraft", Role.ADMIN);
        Aircraft existing = aircraft.findById(aircraftId).orElseThrow(() -> new NotFoundException(AIRCRAFT_NOT_FOUND));
        AircraftRequest valid = validate(request, aircraftId);
        if (valid.airlineId() != existing.airline().id() && aircraft.hasFlights(aircraftId)) {
            new ValidationErrors()
                    .add(AIRLINE_ID, "The airline can't change: this aircraft already has flights, whose numbers "
                            + "carry " + existing.airline().name() + "'s code.")
                    .throwIfAny();
        }
        return aircraft.update(aircraftId, valid);
    }

    /** Checks every field at once and returns the request with the registration and model normalised. */
    private AircraftRequest validate(AircraftRequest request, Long excludeId) {
        Objects.requireNonNull(request, "request");
        ValidationErrors errors = new ValidationErrors();

        if (airlines.findById(request.airlineId()).isEmpty()) {
            errors.add(AIRLINE_ID, "Choose an airline from the list.");
        }

        String registration = request.registration() == null
                ? "" : request.registration().strip().toUpperCase(Locale.ROOT);
        if (registration.isEmpty()) {
            errors.add(REGISTRATION, "Enter the registration, like C-FDAC.");
        } else if (!REGISTRATION_PATTERN.matcher(registration).matches()) {
            errors.add(REGISTRATION, "Use a registration like C-FDAC: 1–2 letters or digits, a dash, then 3–5.");
        } else if (aircraft.existsByRegistration(registration, excludeId)) {
            errors.add(REGISTRATION, "Another aircraft already has the registration " + registration + ".");
        }

        String model = request.model() == null ? "" : request.model().strip();
        if (model.isEmpty()) {
            errors.add(MODEL, "Enter the model, like Airbus A220-300.");
        } else if (model.length() > MODEL_MAX_LENGTH) {
            errors.add(MODEL, "Use at most " + MODEL_MAX_LENGTH + " characters.");
        }

        if (request.seatRows() < 1 || request.seatRows() > MAX_SEAT_ROWS) {
            errors.add(SEAT_ROWS, "Use 1 to " + MAX_SEAT_ROWS + " rows.");
        }
        if (request.seatsPerRow() < 1 || request.seatsPerRow() > MAX_SEATS_PER_ROW) {
            errors.add(SEATS_PER_ROW, "Use 1 to " + MAX_SEATS_PER_ROW + " seats per row.");
        }
        errors.throwIfAny();

        return new AircraftRequest(request.airlineId(), registration, model, request.seatRows(), request.seatsPerRow());
    }
}
