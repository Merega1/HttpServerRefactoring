package httpserver.http;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

public final class HttpHeaders {
    private static final Pattern FIELD_NAME = Pattern.compile("[!#$%&'*+.^_\\x60|~0-9A-Za-z-]+");
    private static final Pattern FIELD_VALUE = Pattern.compile("[\\t\\x20-\\x7e\\x80-\\xff]*");
    private static final HttpHeaders EMPTY = new HttpHeaders(Map.of());

    private final Map<String, List<String>> fields;

    private HttpHeaders(Map<String, List<String>> fields) {
        var snapshot = new LinkedHashMap<String, List<String>>();
        fields.forEach((name, values) -> snapshot.put(name, List.copyOf(values)));
        this.fields = Collections.unmodifiableMap(snapshot);
    }

    public static HttpHeaders empty() {
        return EMPTY;
    }

    public static Builder builder() {
        return new Builder();
    }

    public List<String> values(String name) {
        return fields.getOrDefault(normalize(name), List.of());
    }

    public Optional<String> firstValue(String name) {
        List<String> values = values(name);
        return values.isEmpty() ? Optional.empty() : Optional.of(values.get(0));
    }

    public Map<String, List<String>> asMap() {
        return fields;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof HttpHeaders headers && fields.equals(headers.fields);
    }

    @Override
    public int hashCode() {
        return fields.hashCode();
    }

    static boolean isToken(String name) {
        return FIELD_NAME.matcher(name).matches();
    }

    private static String normalize(String name) {
        return Objects.requireNonNull(name).toLowerCase(Locale.ROOT);
    }

    public static final class Builder {
        private final Map<String, List<String>> fields = new LinkedHashMap<>();

        private Builder() {}

        public Builder add(String name, String value) {
            if (!isToken(name) || !FIELD_VALUE.matcher(value).matches()) {
                throw new IllegalArgumentException("Invalid HTTP header name or value");
            }
            fields.computeIfAbsent(normalize(name), key -> new ArrayList<>()).add(value);
            return this;
        }

        public HttpHeaders build() {
            return fields.isEmpty() ? HttpHeaders.empty() : new HttpHeaders(fields);
        }
    }
}
