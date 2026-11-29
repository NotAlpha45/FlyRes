package com.flyres.ui.view.customers;

import com.flyres.domain.user.Customer;
import com.flyres.ui.component.Formats;
import com.flyres.ui.navigation.ViewContext;
import com.flyres.ui.navigation.ViewId;
import java.util.List;
import javafx.animation.PauseTransition;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.util.Duration;

/**
 * &lt;&lt;boundary&gt;&gt; The agent's Customers screen: a search box and the matching customers. Each search
 * is one {@code CustomerManagementController.searchCustomers} call, run on Enter or once typing pauses.
 * Open (or a double-click) shows the customer's profile; New customer opens the customer form.
 */
public class CustomerListViewController {

    /** How long typing must pause before the search runs by itself. */
    private static final Duration TYPING_PAUSE = Duration.millis(300);

    @FXML
    private TextField searchField;
    @FXML
    private Label summaryLabel;
    @FXML
    private TableView<Customer> customerTable;
    @FXML
    private TableColumn<Customer, String> nameColumn;
    @FXML
    private TableColumn<Customer, String> emailColumn;
    @FXML
    private TableColumn<Customer, String> phoneColumn;
    @FXML
    private TableColumn<Customer, String> sinceColumn;
    @FXML
    private TableColumn<Customer, Customer> actionColumn;

    private final ViewContext context;
    private final PauseTransition typingPause = new PauseTransition(TYPING_PAUSE);

    public CustomerListViewController(ViewContext context) {
        this.context = context;
    }

    @FXML
    private void initialize() {
        nameColumn.setCellValueFactory(cell -> text(cell.getValue().getFullName()));
        emailColumn.setCellValueFactory(cell -> text(cell.getValue().getEmail()));
        phoneColumn.setCellValueFactory(cell -> text(cell.getValue().getPhone().orElse("—")));
        sinceColumn.setCellValueFactory(cell -> text(Formats.date(cell.getValue().getCreatedAt().toLocalDate())));
        actionColumn.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        actionColumn.setCellFactory(unused -> new OpenButtonCell());
        customerTable.setRowFactory(table -> {
            TableRow<Customer> row = new TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    openProfile(row.getItem());
                }
            });
            return row;
        });

        typingPause.setOnFinished(event -> search());
        searchField.textProperty().addListener((observable, oldText, newText) -> typingPause.playFromStart());
        search();
    }

    /** Runs {@code query} again, e.g. when coming back from a profile. */
    public void restoreSearch(String query) {
        searchField.setText(query);
        search();
    }

    /** Enter in the search box searches at once. */
    @FXML
    private void onSearch() {
        search();
    }

    @FXML
    private void onNewCustomer() {
        context.router().goTo(ViewId.CUSTOMER_FORM);
    }

    private void search() {
        typingPause.stop();
        String query = searchField.getText().strip();
        List<Customer> found = context.backend().customers()
                .searchCustomers(context.session().requireUser(), query);
        customerTable.getItems().setAll(found);
        summaryLabel.setText(summary(query, found.size()));
        Label placeholder = new Label(query.isEmpty() ? "No customers yet." : "No customers match \"" + query + "\".");
        placeholder.getStyleClass().add("empty-state");
        customerTable.setPlaceholder(placeholder);
    }

    private void openProfile(Customer customer) {
        String query = searchField.getText();
        CustomerProfileViewController profile = context.router().goTo(ViewId.CUSTOMER_PROFILE);
        profile.showCustomer(customer.getId(), query);
    }

    private static String summary(String query, int count) {
        String customers = count + (count == 1 ? " customer" : " customers");
        return query.isEmpty() ? customers : customers + " match \"" + query + "\"";
    }

    private static ReadOnlyStringWrapper text(String value) {
        return new ReadOnlyStringWrapper(value);
    }

    /** An Open button in each row. */
    private final class OpenButtonCell extends TableCell<Customer, Customer> {
        private final Button button = new Button("Open");

        private OpenButtonCell() {
            button.getStyleClass().add("small");
            button.setOnAction(event -> openProfile(getItem()));
        }

        @Override
        protected void updateItem(Customer item, boolean empty) {
            super.updateItem(item, empty);
            setGraphic(empty || item == null ? null : button);
        }
    }
}
