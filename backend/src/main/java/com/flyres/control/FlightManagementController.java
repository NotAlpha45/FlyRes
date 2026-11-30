package com.flyres.control;

import com.flyres.common.exception.BookingException;
import com.flyres.common.exception.NotFoundException;
import com.flyres.common.exception.ValidationException;
import com.flyres.common.validation.ValidationErrors;
import com.flyres.data.TransactionRunner;
import com.flyres.domain.flight.Aircraft;
import com.flyres.domain.flight.AircraftOverview;
import com.flyres.domain.flight.AircraftRequest;
import com.flyres.domain.flight.Airline;
import com.flyres.domain.flight.Airport;
import com.flyres.domain.booking.ArchiveImpact;
import com.flyres.domain.booking.Reservation;
import com.flyres.domain.flight.Flight;
import com.flyres.domain.flight.FlightRequest;
import com.flyres.domain.flight.FlightStatus;
import com.flyres.domain.flight.FlightStatusFilter;
import com.flyres.domain.flight.FlightSummary;
import com.flyres.domain.flight.FlightUpdate;
import com.flyres.domain.flight.Route;
import com.flyres.domain.flight.RouteOverview;
import com.flyres.domain.user.Role;
import com.flyres.domain.user.User;
import com.flyres.repository.AircraftRepository;
import com.flyres.repository.AirlineRepository;
import com.flyres.repository.AirportRepository;
import com.flyres.repository.FlightRepository;
import com.flyres.repository.PaymentRepository;
import com.flyres.repository.ReservationRepository;
import com.flyres.repository.RouteRepository;
import com.flyres.repository.SeatRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * &lt;&lt;control&gt;&gt; Flight management for administrators: the fleet (aircraft), the route network and the
 * flights themselves (create, update and archive). Every method is for {@code ADMIN}s only. Airlines and airports are seed data and
 * are only read here.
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

    /** Field names of the route form. */
    public static final String ORIGIN = "origin";
    public static final String DESTINATION = "destination";

    public static final String ROUTE_EXISTS = "This route already exists.";

    /** Field names of the flight form and the Flights filter. */
    public static final String FLIGHT_NUMBER = "flightNumber";
    public static final String ROUTE_ID = "routeId";
    public static final String AIRCRAFT_ID = "aircraftId";
    public static final String DEPARTURE = "departure";
    public static final String ARRIVAL = "arrival";
    public static final String PRICE = "priceCents";
    public static final String FROM = "from";
    public static final String TO = "to";

    public static final Duration MAX_FLIGHT_DURATION = Duration.ofHours(20);
    /** $10,000. */
    public static final long MAX_PRICE_CENTS = 1_000_000;

    public static final String FLIGHT_NOT_FOUND = "This flight was not found.";
    public static final String FLIGHT_NOT_EDITABLE = "Departed or archived flights can't be changed.";

    /** The airline's 2-character code and 1–4 digits: {@code WS205}, {@code F8601}. */
    private static final Pattern FLIGHT_NUMBER_PATTERN = Pattern.compile("^[A-Z0-9]{2}[0-9]{1,4}$");

    private final AircraftRepository aircraft;
    private final AirlineRepository airlines;
    private final RouteRepository routes;
    private final AirportRepository airports;
    private final FlightRepository flights;
    private final SeatRepository seats;
    private final ReservationRepository reservations;
    private final PaymentRepository payments;
    private final TransactionRunner transactions;
    private final Clock clock;

    public FlightManagementController(AircraftRepository aircraft, AirlineRepository airlines, RouteRepository routes,
                                      AirportRepository airports, FlightRepository flights, SeatRepository seats,
                                      TransactionRunner transactions, Clock clock) {
        this(aircraft, airlines, routes, airports, flights, seats, null, null, transactions, clock);
    }

    public FlightManagementController(AircraftRepository aircraft, AirlineRepository airlines, RouteRepository routes,
                                      AirportRepository airports, FlightRepository flights, SeatRepository seats,
                                      ReservationRepository reservations, PaymentRepository payments,
                                      TransactionRunner transactions, Clock clock) {
        this.aircraft = Objects.requireNonNull(aircraft);
        this.airlines = Objects.requireNonNull(airlines);
        this.routes = Objects.requireNonNull(routes);
        this.airports = Objects.requireNonNull(airports);
        this.flights = Objects.requireNonNull(flights);
        this.seats = Objects.requireNonNull(seats);
        this.reservations = reservations;
        this.payments = payments;
        this.transactions = Objects.requireNonNull(transactions);
        this.clock = Objects.requireNonNull(clock);
    }

    // ---------- Flights (FLY-19) ----------

    /**
     * Flights departing from {@code from} to {@code to} (both days included) that match {@code filter}, including
     * departed and archived ones, sorted by departure.
     */
    public List<FlightSummary> listFlights(User actor, LocalDate from, LocalDate to, FlightStatusFilter filter) {
        Access.require(actor, "manage flights", Role.ADMIN);
        ValidationErrors errors = new ValidationErrors();
        if (from == null) {
            errors.add(FROM, "Choose a start date.");
        }
        if (to == null) {
            errors.add(TO, "Choose an end date.");
        } else if (from != null && to.isBefore(from)) {
            errors.add(TO, "Choose an end date on or after the start date.");
        }
        errors.throwIfAny();
        return flights.findAllForAdmin(from.atStartOfDay(), to.plusDays(1).atStartOfDay(),
                filter == null ? FlightStatusFilter.ALL : filter, LocalDateTime.now(clock));
    }

    /** Counts the confirmed reservations and refund total that would be affected by archiving. */
    public ArchiveImpact previewArchive(User actor, long flightId) {
        Access.require(actor, "manage flights", Role.ADMIN);
        Flight flight = findFlightForArchive(flightId);
        if (flight.isDeparted(clock)) {
            return new ArchiveImpact(0, 0);
        }
        requireArchiveDependencies();
        List<Reservation> confirmed = reservations.findConfirmedByFlight(flightId);
        long refundTotal = confirmed.stream().mapToLong(Reservation::getAmountCents).sum();
        return new ArchiveImpact(confirmed.size(), refundTotal);
    }

    /** Archives a flight and, only for upcoming flights, cancels and refunds every confirmed reservation. */
    public ArchiveImpact archiveFlight(User actor, long flightId) {
        Access.require(actor, "manage flights", Role.ADMIN);
        Flight flight = findFlightForArchive(flightId);
        requireArchiveDependencies();

        return transactions.inTransaction(() -> {
            // Decide once at the start of the transaction so the impact and state changes agree even if
            // departure time passes while the transaction is processing.
            boolean departed = flight.isDeparted(clock);
            List<Reservation> confirmed = departed ? List.of() : reservations.findConfirmedByFlight(flightId);
            long refundTotal = confirmed.stream().mapToLong(Reservation::getAmountCents).sum();
            ArchiveImpact impact = new ArchiveImpact(confirmed.size(), refundTotal);

            flights.markArchived(flightId);
            flight.archive();

            if (!departed) {
                LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
                for (Reservation reservation : confirmed) {
                    reservation.cancel(now);
                    reservations.markCancelled(reservation.getId(), now);
                    payments.markRefunded(reservation.getId(), now);
                }
            }
            return impact;
        });
    }

    private Flight findFlightForArchive(long flightId) {
        Flight flight = flights.findById(flightId)
                .orElseThrow(() -> new NotFoundException(FLIGHT_NOT_FOUND));
        if (flight.getStatus() == FlightStatus.ARCHIVED) {
            throw new BookingException("This flight is already removed.");
        }
        return flight;
    }

    private void requireArchiveDependencies() {
        if (reservations == null || payments == null) {
            throw new IllegalStateException("Archive repositories are not configured");
        }
    }

    /**
     * Creates a SCHEDULED flight and one seat per position of its aircraft's layout, in one transaction. The flight
     * number must carry the aircraft's airline code, and the aircraft must be free for the whole flight.
     */
    public Flight createFlight(User actor, FlightRequest request) {
        Access.require(actor, "manage flights", Role.ADMIN);
        Objects.requireNonNull(request, "request");
        ValidationErrors errors = new ValidationErrors();

        String number = request.flightNumber() == null
                ? "" : request.flightNumber().strip().toUpperCase(Locale.ROOT);
        if (number.isEmpty()) {
            errors.add(FLIGHT_NUMBER, "Enter the flight number, like WS205.");
        } else if (!FLIGHT_NUMBER_PATTERN.matcher(number).matches()) {
            errors.add(FLIGHT_NUMBER, "Use the airline's 2-character code and 1 to 4 digits, like WS205.");
        }
        if (routes.findById(request.routeId()).isEmpty()) {
            errors.add(ROUTE_ID, "Choose a route from the list.");
        }
        Optional<Aircraft> plane = aircraft.findById(request.aircraftId());
        if (plane.isEmpty()) {
            errors.add(AIRCRAFT_ID, "Choose an aircraft from the list.");
        } else if (!errors.has(FLIGHT_NUMBER) && !number.startsWith(plane.get().airline().code())) {
            Airline airline = plane.get().airline();
            errors.add(FLIGHT_NUMBER, plane.get().registration() + " belongs to " + airline.name()
                    + ", so its flight numbers start with " + airline.code() + ".");
        }
        LocalDateTime departure = minutes(request.departure());
        LocalDateTime arrival = minutes(request.arrival());
        checkSchedule(errors, departure, arrival, request.priceCents());
        errors.throwIfAny();

        Aircraft chosen = plane.orElseThrow();
        FlightRequest valid = new FlightRequest(number, request.routeId(), chosen.id(), departure, arrival,
                request.priceCents());
        return transactions.inTransaction(() -> {
            checkConflicts(number, chosen, departure, arrival, null);
            Flight created = flights.insert(valid);
            seats.insertForFlight(created.getId(), chosen.seatRows(), chosen.seatsPerRow());
            return created;
        });
    }

    /**
     * Changes a flight's departure, arrival and price. Only SCHEDULED flights that have not departed can change;
     * the number, route and aircraft are fixed. Existing reservations keep the amount they paid.
     */
    public Flight updateFlight(User actor, long flightId, FlightUpdate update) {
        Access.require(actor, "manage flights", Role.ADMIN);
        Objects.requireNonNull(update, "update");
        Flight flight = flights.findById(flightId).orElseThrow(() -> new NotFoundException(FLIGHT_NOT_FOUND));
        if (!flight.isEditable(clock)) {
            throw new BookingException(FLIGHT_NOT_EDITABLE);
        }
        LocalDateTime departure = minutes(update.departure());
        LocalDateTime arrival = minutes(update.arrival());
        ValidationErrors errors = new ValidationErrors();
        checkSchedule(errors, departure, arrival, update.priceCents());
        errors.throwIfAny();

        return transactions.inTransaction(() -> {
            checkConflicts(flight.getFlightNumber(), flight.getAircraft(), departure, arrival, flightId);
            flights.update(flightId, new FlightUpdate(departure, arrival, update.priceCents()));
            return flights.findById(flightId).orElseThrow();
        });
    }

    /** The time and price rules shared by create and update. */
    private void checkSchedule(ValidationErrors errors, LocalDateTime departure, LocalDateTime arrival,
                               long priceCents) {
        if (departure == null) {
            errors.add(DEPARTURE, "Choose the departure date and time.");
        } else if (!departure.isAfter(LocalDateTime.now(clock))) {
            errors.add(DEPARTURE, "Choose a departure in the future.");
        }
        if (arrival == null) {
            errors.add(ARRIVAL, "Choose the arrival date and time.");
        } else if (departure != null && !arrival.isAfter(departure)) {
            errors.add(ARRIVAL, "Arrival must be after departure.");
        } else if (departure != null && Duration.between(departure, arrival).compareTo(MAX_FLIGHT_DURATION) > 0) {
            errors.add(ARRIVAL, "A flight can last at most " + MAX_FLIGHT_DURATION.toHours() + " hours.");
        }
        if (priceCents <= 0) {
            errors.add(PRICE, "Enter a price above $0.");
        } else if (priceCents > MAX_PRICE_CENTS) {
            errors.add(PRICE, "Use a price of at most $10,000.");
        }
    }

    /** Rules that need the database: the same number can't depart twice at once, and an aircraft flies one flight. */
    private void checkConflicts(String number, Aircraft plane, LocalDateTime departure, LocalDateTime arrival,
                                Long excludeId) {
        ValidationErrors errors = new ValidationErrors();
        if (flights.existsByNumberAndDeparture(number, departure, excludeId)) {
            errors.add(DEPARTURE, number + " already departs at that time.");
        }
        flights.findOverlappingFlight(plane.id(), departure, arrival, excludeId).ifPresent(other ->
                errors.add(AIRCRAFT_ID, plane.registration() + " is already flying " + other.getFlightNumber()
                        + " at that time."));
        errors.throwIfAny();
    }

    /** Flight times are stored to the minute. */
    private static LocalDateTime minutes(LocalDateTime time) {
        return time == null ? null : time.truncatedTo(ChronoUnit.MINUTES);
    }

    // ---------- Routes (FLY-18) ----------

    /** Every route, sorted by origin then destination, each with its number of upcoming scheduled flights. */
    public List<RouteOverview> listRoutes(User actor) {
        Access.require(actor, "manage routes", Role.ADMIN);
        return routes.findAll(LocalDateTime.now(clock));
    }

    /** Every airport, for the route form's pickers. */
    public List<Airport> listAirports(User actor) {
        Access.require(actor, "manage routes", Role.ADMIN);
        return airports.findAll();
    }

    /**
     * Adds the route from {@code originCode} to {@code destinationCode} and, if {@code includeReturn}, the way back
     * unless it already exists, in one transaction. Returns the routes actually created (one or two).
     */
    public List<Route> addRoute(User actor, String originCode, String destinationCode, boolean includeReturn) {
        Access.require(actor, "manage routes", Role.ADMIN);
        ValidationErrors errors = new ValidationErrors();
        Optional<Airport> origin = airport(errors, ORIGIN, originCode, "Choose the origin airport.");
        Optional<Airport> destination = airport(errors, DESTINATION, destinationCode, "Choose the destination airport.");
        if (origin.isPresent() && destination.isPresent() && origin.get().id() == destination.get().id()) {
            errors.add(DESTINATION, "Choose a destination different from the origin.");
        }
        errors.throwIfAny();

        long from = origin.orElseThrow().id();
        long to = destination.orElseThrow().id();
        return transactions.inTransaction(() -> {
            if (routes.exists(from, to)) {
                throw new ValidationException(DESTINATION, ROUTE_EXISTS);
            }
            List<Route> created = new ArrayList<>();
            created.add(routes.insert(from, to));
            if (includeReturn && !routes.exists(to, from)) {
                created.add(routes.insert(to, from));
            }
            return List.copyOf(created);
        });
    }

    private Optional<Airport> airport(ValidationErrors errors, String field, String code, String missingMessage) {
        String normalized = code == null ? "" : code.strip().toUpperCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            errors.add(field, missingMessage);
            return Optional.empty();
        }
        Optional<Airport> found = airports.findByCode(normalized);
        if (found.isEmpty()) {
            errors.add(field, "Choose an airport from the list.");
        }
        return found;
    }

    // ---------- Aircraft (FLY-17) ----------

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
