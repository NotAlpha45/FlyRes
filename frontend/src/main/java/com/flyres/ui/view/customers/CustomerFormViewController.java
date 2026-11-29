package com.flyres.ui.view.customers;

import static com.flyres.control.CustomerManagementController.EMAIL;
import static com.flyres.control.CustomerManagementController.FIRST_NAME;
import static com.flyres.control.CustomerManagementController.LAST_NAME;
import static com.flyres.control.CustomerManagementController.PHONE;

import com.flyres.common.exception.AccessDeniedException;
import com.flyres.common.exception.ValidationException;
import com.flyres.control.CreatedCustomer;
import com.flyres.control.NewCustomerRequest;
import com.flyres.domain.user.Customer;
import com.flyres.ui.component.FormValidator;
import com.flyres.ui.component.Toasts;
import com.flyres.ui.navigation.ViewContext;
import com.flyres.ui.navigation.ViewId;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar.ButtonData;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * &lt;&lt;boundary&gt;&gt; The agent's form for a customer's details. In create mode, Save calls
 * {@code CustomerManagementController.createCustomer} once, shows the temporary password in a dialog exactly
 * once, then opens the new customer's profile. Errors appear inline under their fields.
 */
public class CustomerFormViewController {

    @FXML
    private TextField firstNameField;
    @FXML
    private Label firstNameError;
    @FXML
    private TextField lastNameField;
    @FXML
    private Label lastNameError;
    @FXML
    private TextField emailField;
    @FXML
    private Label emailError;
    @FXML
    private TextField phoneField;
    @FXML
    private Label phoneError;
    @FXML
    private Button saveButton;

    private final ViewContext context;
    private FormValidator form;

    public CustomerFormViewController(ViewContext context) {
        this.context = context;
    }

    @FXML
    private void initialize() {
        form = new FormValidator()
                .field(FIRST_NAME, firstNameField, firstNameError)
                .field(LAST_NAME, lastNameField, lastNameError)
                .field(EMAIL, emailField, emailError)
                .field(PHONE, phoneField, phoneError);
        Platform.runLater(firstNameField::requestFocus);
    }

    @FXML
    private void onSave() {
        form.clearErrors();
        NewCustomerRequest request = new NewCustomerRequest(
                firstNameField.getText(), lastNameField.getText(), emailField.getText(), phoneField.getText());
        CreatedCustomer created;
        try {
            created = context.backend().customers().createCustomer(context.session().requireUser(), request);
        } catch (ValidationException e) {
            e.getFieldErrors().forEach(form::showError);
            form.focusFirstError();
            return;
        } catch (AccessDeniedException e) {
            Toasts.error(saveButton, e.getMessage());
            return;
        }
        showTemporaryPassword(created);
        Customer customer = created.customer();
        Toasts.success(saveButton, "Customer " + customer.getFullName() + " created.");
        CustomerProfileViewController profile = context.router().goTo(ViewId.CUSTOMER_PROFILE);
        profile.showCustomer(customer.getId(), "");
    }

    @FXML
    private void onCancel() {
        context.router().goTo(ViewId.CUSTOMERS);
    }

    /** The only place the temporary password is ever shown; it is not kept after the dialog closes. */
    private void showTemporaryPassword(CreatedCustomer created) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(saveButton.getScene().getWindow());
        dialog.setTitle("Customer created");
        dialog.setHeaderText("Account created for " + created.customer().getFullName());

        Label message = new Label("Give this temporary password to the customer now. It will not be shown again.");
        message.setWrapText(true);

        TextField password = new TextField(created.temporaryPassword());
        password.setEditable(false);
        password.getStyleClass().add("temporary-password");
        HBox.setHgrow(password, Priority.ALWAYS);

        Button copy = new Button("Copy");
        copy.setOnAction(event -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(password.getText());
            Clipboard.getSystemClipboard().setContent(content);
            copy.setText("Copied");
        });

        HBox passwordRow = new HBox(password, copy);
        passwordRow.getStyleClass().add("button-row");
        VBox body = new VBox(message, passwordRow);
        body.getStyleClass().add("dialog-body");

        DialogPane pane = dialog.getDialogPane();
        pane.getStylesheets().setAll(saveButton.getScene().getStylesheets());
        pane.setContent(body);
        pane.getButtonTypes().setAll(new ButtonType("Done", ButtonData.OK_DONE));

        Platform.runLater(password::selectAll);
        dialog.showAndWait();
    }
}
