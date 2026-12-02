# FlyRes demo walkthrough

This walkthrough takes about 10 minutes on a fresh database. It demonstrates the customer, agent, and administrator roles and uses only simulated card numbers.

## Prepare the demo

1. Build the release package with `./gradlew packageSubmission`.
2. Extract `build/distributions/FlyRes-submission.zip` and launch `FlyRes.jar` with JDK 21. For a clean demo, remove `~/.flyres` first (on Windows, `%USERPROFILE%\.flyres`) and start the app again. The first launch creates the database and seeds flights relative to today.
3. Keep the README nearby for the demo credentials and payment card outcomes. Use `4242 4242 4242 4242` for approval and `4000 0000 0000 0002` for a decline.

## Customer: offers, search, booking, trips (about 4 minutes)

1. Sign in as Maya: `maya@example.com` / `Customer#2026`. On her first login this month, review the offers dialog. Open an offer's **Find flights** action and point out that the search is prefilled for the offer's route.
2. Open flight search. Search a route with available flights, select an airline filter (for example Air Canada), and show the filtered results. Open a flight and choose an available seat.
3. Continue to payment. Enter a cardholder name, `4242 4242 4242 4242`, a future expiry, and any three-digit security code. Submit and show the booking confirmation.
4. Repeat the search and booking flow for a different available seat, this time using `4000 0000 0000 0002`. Show the declined payment message and that no successful booking is created for that attempt.
5. Open **My trips**, choose Maya's upcoming booking and change to another available seat. Return to its details and cancel it, confirming the refund prompt. Point out the updated trip status.

## Flight agent: customer service (about 2 minutes)

1. Log out and sign in as `agent@flyres.ca` / `Agent#2026`.
2. Open customer management and create a demo customer with a unique email address. Show the validation if a required field is left empty, then save the complete profile.
3. Open the new profile, edit a contact detail, and save. Start a booking for that customer, choose a flight and seat, and complete payment with the approval card. The booking is recorded for the selected customer.
4. Open the schedule, select a flight, and show its passenger list.

## Administrator: operations and promotions (about 3 minutes)

1. Log out and sign in as `admin@flyres.ca` / `Admin#2026`.
2. Open aircraft management and review the aircraft list. Add an aircraft if the form permits a unique registration, or use an existing aircraft for the following flight.
3. Open routes and add a route between airports that is not already listed, if available.
4. Open flight management and create a flight for a future date using an existing route and aircraft. Edit its price and save.
5. Remove a future flight with confirmed reservations. Review the confirmation showing the reservation/refund impact and confirm. Open the affected reservations or payment records to show the refunds.
6. Open promotions and create a route discount scheduled for the current month. Save it and show that it appears in the promotion list and is eligible for matching customer searches.

## Close the demo

Sign out and close the app. To restore the original demo data before another run, delete the `.flyres` folder from the user's home directory and relaunch. The reset deletes all local demo changes.
