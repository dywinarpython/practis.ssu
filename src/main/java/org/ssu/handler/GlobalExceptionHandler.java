package org.ssu.handler;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.ssu.exception.ApiErrorResponse;
import org.ssu.exception.ApiFieldError;
import org.ssu.exception.BadRequestException;
import org.ssu.exception.ConflictException;
import org.ssu.exception.ResourceNotFoundException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.exc.MismatchedInputException;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final String VALIDATION_FAILED = "Проверьте указанные поля запроса.";
    private static final String INTERNAL_ERROR = "На сервере произошла непредвиденная ошибка.";

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNotFound(ResourceNotFoundException ex, HttpServletRequest request) {
        return buildResponse(HttpStatus.NOT_FOUND, ex.getMessage(), request, null);
    }

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<ApiErrorResponse> handleConflict(ConflictException ex, HttpServletRequest request) {
        return buildResponse(HttpStatus.CONFLICT, ex.getMessage(), request, null);
    }

    @ExceptionHandler(BadRequestException.class)
    public ResponseEntity<ApiErrorResponse> handleBadRequest(BadRequestException ex, HttpServletRequest request) {
        return buildResponse(HttpStatus.BAD_REQUEST, ex.getMessage(), request, null);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiErrorResponse> handleConstraintViolation(ConstraintViolationException ex,
                                                                     HttpServletRequest request) {
        List<ApiFieldError> fieldErrors = ex.getConstraintViolations().stream()
                .map(violation -> fieldError(violation.getPropertyPath().toString(),
                        violation.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName(),
                        violation.getMessage()))
                .toList();
        return buildResponse(HttpStatus.BAD_REQUEST, VALIDATION_FAILED, request, fieldErrors);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiErrorResponse> handleDataIntegrity(DataIntegrityViolationException ex,
                                                               HttpServletRequest request) {
        String message = "Операция нарушает целостность данных.";
        if (ex.getMostSpecificCause() instanceof SQLException sqlException && sqlException.getSQLState() != null) {
            message = switch (sqlException.getSQLState()) {
                case "23502" -> "Не указано обязательное значение.";
                case "23503" -> "Связанная запись отсутствует или используется другими записями.";
                case "23505" -> "Запись с таким уникальным значением уже существует.";
                case "23514" -> "Одно из значений не соответствует ограничениям данных.";
                default -> message;
            };
        }
        return buildResponse(HttpStatus.CONFLICT, message, request, null);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiErrorResponse> handleIllegalArgument(IllegalArgumentException ex,
                                                                 HttpServletRequest request) {
        return buildResponse(HttpStatus.BAD_REQUEST, "Передано недопустимое значение.", request, null);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleGeneric(Exception ex, HttpServletRequest request) {
        log.error("Ошибка при обработке {} {}", request.getMethod(), request.getRequestURI(), ex);
        return buildResponse(HttpStatus.INTERNAL_SERVER_ERROR, INTERNAL_ERROR, request, null);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<ApiFieldError> fieldErrors = ex.getBindingResult().getFieldErrors().stream()
                .map(error -> fieldError(error.getField(), error.getCode(), error.getDefaultMessage()))
                .toList();
        return handleExceptionInternal(ex, errorBody(status, VALIDATION_FAILED, extractPath(request), fieldErrors),
                headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String message = ex.getCause() == null
                ? "Добавьте JSON в тело запроса."
                : "Тело запроса должно содержать корректный JSON ожидаемой структуры.";
        List<ApiFieldError> fieldErrors = null;
        if (ex.getCause() instanceof JacksonException jacksonException) {
            String field = jacksonException.getPath().stream()
                    .map(JacksonException.Reference::getPropertyName)
                    .filter(Objects::nonNull)
                    .collect(Collectors.joining("."));
            if (!field.isEmpty()) {
                Class<?> targetType = jacksonException instanceof MismatchedInputException mismatch
                        ? mismatch.getTargetType() : null;
                message = VALIDATION_FAILED;
                fieldErrors = List.of(fieldError(field, null, expectedValue(targetType)));
            }
        }
        return handleExceptionInternal(ex, errorBody(status, message, extractPath(request), fieldErrors),
                headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (status.is5xxServerError()) {
            log.error("Ошибка при обработке запроса {}", extractPath(request), ex);
        }

        Object response = body instanceof ApiErrorResponse ? body
                : errorBody(status, frameworkMessage(ex, status), extractPath(request), null);
        HttpHeaders responseHeaders = new HttpHeaders();
        responseHeaders.putAll(headers);
        responseHeaders.setContentType(MediaType.APPLICATION_JSON);
        return super.handleExceptionInternal(ex, response, responseHeaders, status, request);
    }

    private String frameworkMessage(Exception ex, HttpStatusCode status) {
        if (status.is5xxServerError()) {
            return status.value() == 503 ? "Сервис временно недоступен. Повторите запрос позже." : INTERNAL_ERROR;
        }
        return switch (ex) {
            case MethodArgumentTypeMismatchException mismatch ->
                    "Неверное значение параметра «" + mismatch.getName() + "». "
                            + expectedValue(mismatch.getRequiredType());
            case MissingServletRequestParameterException missing ->
                    "Укажите обязательный параметр «" + missing.getParameterName() + "».";
            case MissingRequestHeaderException missing ->
                    "Укажите обязательный заголовок «" + missing.getHeaderName() + "».";
            case MissingServletRequestPartException missing ->
                    "Добавьте обязательную часть запроса «" + missing.getRequestPartName() + "».";
            case HttpRequestMethodNotSupportedException method ->
                    "Метод " + method.getMethod() + " не поддерживается для этого адреса.";
            default -> switch (status.value()) {
                case 404 -> "По указанному адресу ничего не найдено.";
                case 406 -> "Укажите application/json в заголовке Accept.";
                case 413 -> "Размер запроса превышает допустимый предел.";
                case 415 -> "Этот формат тела запроса не поддерживается. Передайте JSON с типом application/json.";
                default -> statusTitle(status) + ".";
            };
        };
    }

    private String expectedValue(Class<?> type) {
        if (type == null) {
            return "Значение имеет неверный формат.";
        }
        if (type.isEnum()) {
            String values = Arrays.stream(type.getEnumConstants())
                    .map(value -> ((Enum<?>) value).name())
                    .collect(Collectors.joining(", "));
            return "Допустимые значения: " + values + ".";
        }
        if (type == Integer.class || type == int.class || type == Long.class || type == long.class) {
            return "Ожидается целое число.";
        }
        if (Number.class.isAssignableFrom(type)) {
            return "Ожидается число.";
        }
        if (type == LocalDateTime.class) {
            return "Ожидаются дата и время в формате ISO 8601, например 2026-11-30T14:30:00.";
        }
        if (type == String.class) {
            return "Ожидается строка.";
        }
        return "Значение имеет неверный формат.";
    }

    private ApiFieldError fieldError(String field, String code, String message) {
        String fieldName = field.substring(field.lastIndexOf('.') + 1);
        String localizedMessage = switch (code) {
            case "Pattern" -> fieldName.equals("phone")
                    ? "Укажите телефон длиной от 5 до 20 символов. Допустимы цифры, плюс, скобки, дефис и пробелы."
                    : message;
            case "AssertTrue" -> switch (fieldName) {
                case "anyFieldProvided" -> "Укажите хотя бы одно поле для обновления.";
                case "fromAndToDifferent" -> "Отправитель и получатель должны быть разными ответственными лицами.";
                default -> message;
            };
            case null, default -> message;
        };
        return ApiFieldError.builder().field(field).message(localizedMessage).build();
    }

    private String extractPath(WebRequest request) {
        String description = request.getDescription(false);
        return description.startsWith("uri=") ? description.substring(4) : description;
    }

    private ResponseEntity<ApiErrorResponse> buildResponse(HttpStatus status, String message, HttpServletRequest request,
                                                           List<ApiFieldError> fieldErrors) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON)
                .body(errorBody(status, message, request.getRequestURI(), fieldErrors));
    }

    private ApiErrorResponse errorBody(HttpStatusCode status, String message, String path,
                                       List<ApiFieldError> fieldErrors) {
        return ApiErrorResponse.builder()
                .timestamp(LocalDateTime.now())
                .status(status.value())
                .error(statusTitle(status))
                .message(message)
                .path(path)
                .fieldErrors(fieldErrors)
                .build();
    }

    private String statusTitle(HttpStatusCode status) {
        return switch (status.value()) {
            case 400 -> "Некорректный запрос";
            case 401 -> "Требуется аутентификация";
            case 403 -> "Доступ запрещён";
            case 404 -> "Ресурс не найден";
            case 405 -> "Метод не поддерживается";
            case 406 -> "Формат ответа не поддерживается";
            case 409 -> "Конфликт данных";
            case 413 -> "Слишком большой запрос";
            case 415 -> "Формат запроса не поддерживается";
            case 422 -> "Запрос содержит некорректные данные";
            case 429 -> "Слишком много запросов";
            case 500 -> "Внутренняя ошибка сервера";
            case 503 -> "Сервис недоступен";
            default -> status.is5xxServerError() ? "Ошибка сервера" : "Ошибка запроса";
        };
    }
}
