package src;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSyntaxException;

final class GameProtocol {
    private static final String VERSION = "2.0";
    private static final Gson GSON = new GsonBuilder().serializeNulls().create();

    private GameProtocol() {
    }

    static JsonObject params() {
        return new JsonObject();
    }

    static Request parseRequest(String line) throws RpcException {
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(line);
        } catch (JsonSyntaxException exception) {
            throw new RpcException(-32700, "Parse error.", JsonNull.INSTANCE);
        }
        if (!parsed.isJsonObject()) {
            throw new RpcException(-32600, "Invalid request.", JsonNull.INSTANCE);
        }

        JsonObject request = parsed.getAsJsonObject();
        JsonElement id = request.get("id");
        if (id == null || !isValidId(id)) {
            throw new RpcException(-32600, "A string or numeric request id is required.", JsonNull.INSTANCE);
        }
        JsonElement version = request.get("jsonrpc");
        JsonElement method = request.get("method");
        if (!isString(version) || !VERSION.equals(version.getAsString())
                || !isString(method) || method.getAsString().isEmpty()) {
            throw new RpcException(-32600, "Invalid request.", id);
        }

        JsonObject params = new JsonObject();
        JsonElement paramsElement = request.get("params");
        if (paramsElement != null) {
            if (!paramsElement.isJsonObject()) {
                throw new RpcException(-32602, "Parameters must be an object.", id);
            }
            params = paramsElement.getAsJsonObject();
        }
        return new Request(id.deepCopy(), method.getAsString(), params);
    }

    static void writeResult(PrintWriter output, JsonElement id, JsonElement result) throws IOException {
        JsonObject response = new JsonObject();
        response.addProperty("jsonrpc", VERSION);
        response.add("id", id);
        response.add("result", result);
        write(output, response);
    }

    static void writeError(PrintWriter output, JsonElement id, int code, String message) throws IOException {
        JsonObject error = new JsonObject();
        error.addProperty("code", code);
        error.addProperty("message", message == null ? "Internal error." : message);
        JsonObject response = new JsonObject();
        response.addProperty("jsonrpc", VERSION);
        response.add("id", id == null ? JsonNull.INSTANCE : id);
        response.add("error", error);
        write(output, response);
    }

    static String requireString(JsonObject object, String name) throws RpcException {
        JsonElement value = object.get(name);
        if (!isString(value)) {
            throw new RpcException(-32602, "Parameter '" + name + "' must be a string.");
        }
        return value.getAsString();
    }

    static int requireInteger(JsonObject object, String name) throws RpcException {
        JsonElement value = object.get(name);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new RpcException(-32602, "Parameter '" + name + "' must be an integer.");
        }
        try {
            BigDecimal number = value.getAsBigDecimal();
            return number.intValueExact();
        } catch (NumberFormatException | ArithmeticException exception) {
            throw new RpcException(-32602, "Parameter '" + name + "' must be an integer.");
        }
    }

    private static boolean isString(JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString();
    }

    private static boolean isValidId(JsonElement value) {
        if (value == null) {
            return false;
        }
        if (value.isJsonNull()) {
            return true;
        }
        if (!value.isJsonPrimitive()) {
            return false;
        }
        JsonPrimitive primitive = value.getAsJsonPrimitive();
        return primitive.isString() || primitive.isNumber();
    }

    private static void write(PrintWriter output, JsonObject response) throws IOException {
        output.println(GSON.toJson(response));
        if (output.checkError()) {
            throw new IOException("Could not write JSON-RPC response.");
        }
    }

    static final class Request {
        final JsonElement id;
        final String method;
        final JsonObject params;

        Request(JsonElement id, String method, JsonObject params) {
            this.id = id;
            this.method = method;
            this.params = params;
        }
    }

    static final class RpcException extends IOException {
        private static final long serialVersionUID = 1L;
        final int code;
        final JsonElement id;

        RpcException(int code, String message) {
            this(code, message, JsonNull.INSTANCE);
        }

        RpcException(int code, String message, JsonElement id) {
            super(message);
            this.code = code;
            this.id = id == null ? JsonNull.INSTANCE : id;
        }
    }

    static final class Client {
        private final BufferedReader input;
        private final PrintWriter output;
        private long nextId;

        Client(InputStream input, OutputStream output) {
            this.input = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
            this.output = new PrintWriter(new OutputStreamWriter(output, StandardCharsets.UTF_8), true);
        }

        synchronized JsonObject call(String method, JsonObject params) throws IOException {
            long id = ++nextId;
            JsonObject request = new JsonObject();
            request.addProperty("jsonrpc", VERSION);
            request.addProperty("method", method);
            request.addProperty("id", id);
            request.add("params", params);
            output.println(GSON.toJson(request));
            if (output.checkError()) {
                throw new IOException("Could not write JSON-RPC request.");
            }

            String line = input.readLine();
            if (line == null) {
                throw new IOException("Server disconnected.");
            }
            JsonObject response;
            try {
                JsonElement parsed = JsonParser.parseString(line);
                if (!parsed.isJsonObject()) {
                    throw new IOException("Invalid JSON-RPC response.");
                }
                response = parsed.getAsJsonObject();
            } catch (JsonSyntaxException exception) {
                throw new IOException("Invalid JSON-RPC response.", exception);
            }
            JsonElement responseId = response.get("id");
            JsonElement version = response.get("jsonrpc");
            boolean hasResult = response.has("result");
            boolean hasError = response.has("error");
            if (!isString(version) || !VERSION.equals(version.getAsString())
                    || responseId == null || !responseId.equals(new JsonPrimitive(id))
                    || hasResult == hasError) {
                throw new IOException("Invalid JSON-RPC response.");
            }
            if (hasError) {
                JsonElement errorElement = response.get("error");
                if (!errorElement.isJsonObject()) {
                    throw new IOException("Invalid JSON-RPC error response.");
                }
                JsonObject error = errorElement.getAsJsonObject();
                if (!error.has("code") || !error.get("code").isJsonPrimitive()
                        || !error.get("code").getAsJsonPrimitive().isNumber()
                        || !isString(error.get("message"))) {
                    throw new IOException("Invalid JSON-RPC error response.");
                }
                int errorCode;
                try {
                    errorCode = error.get("code").getAsBigDecimal().intValueExact();
                } catch (NumberFormatException | ArithmeticException exception) {
                    throw new IOException("Invalid JSON-RPC error response.", exception);
                }
                throw new RpcException(errorCode, error.get("message").getAsString(), responseId);
            }
            if (!response.get("result").isJsonObject()) {
                throw new IOException("Invalid JSON-RPC result.");
            }
            return response.getAsJsonObject("result");
        }
    }
}
