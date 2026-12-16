package app.swapr.trade.exception;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.ProblemDetail;
import org.springframework.mock.web.MockHttpServletRequest;

class GlobalExceptionHandlerTest {

  private final GlobalExceptionHandler handler = new GlobalExceptionHandler();
  private final MockHttpServletRequest request = new MockHttpServletRequest("POST", "/v1/offers");

  @Test
  void validationIs400WithFieldErrors() {
    List<FieldError> errors = List.of(new FieldError("listingId", "is required"));

    ProblemDetail problem = handler.invalid(new ValidationException(errors), request);

    assertThat(problem.getStatus()).isEqualTo(400);
    assertThat(problem.getInstance()).hasToString("/v1/offers");
    assertThat(problem.getProperties()).containsEntry("errors", errors);
  }

  @Test
  void conflictWithItemsCarriesTheirIds() {
    UUID item = UUID.randomUUID();

    ProblemDetail problem = handler.conflict(new ConflictException("Some items are unavailable.", List.of(item)),
        request);

    assertThat(problem.getStatus()).isEqualTo(409);
    assertThat(problem.getDetail()).isEqualTo("Some items are unavailable.");
    assertThat(problem.getProperties()).containsEntry("itemIds", List.of(item));
  }

  @Test
  void conflictWithoutItemsHasNoItemIdsProperty() {
    ProblemDetail problem = handler.conflict(new ConflictException("Already pending."), request);

    assertThat(problem.getStatus()).isEqualTo(409);
    assertThat(problem.getProperties()).isNull();
  }

  @Test
  void notFoundForbiddenAndUnavailableMapToTheirStatuses() {
    assertThat(handler.notFound(new NotFoundException("x"), request).getStatus()).isEqualTo(404);
    assertThat(handler.forbidden(new ForbiddenException("x"), request).getStatus()).isEqualTo(403);
    assertThat(handler.unavailable(new ListingServiceUnavailableException("x"), request).getStatus())
        .isEqualTo(503);
  }
}
