package com.flippingcopilot.controller;

import com.flippingcopilot.model.*;
import com.flippingcopilot.rs.*;
import java.util.function.*;
import com.flippingcopilot.ui.graph.model.Data;
import com.flippingcopilot.util.ProtoUtils;
import com.google.inject.Singleton;
import com.google.protobuf.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.callback.ClientThread;
import okhttp3.*;

import javax.inject.Inject;
import java.io.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

import static com.flippingcopilot.util.FormatUtil.formatDuration;
import static com.flippingcopilot.util.FormatUtil.formatSize;


/** The plugin's HTTP surface against the copilot backend, all of it the v2 protobuf contract (servergolang/api-contract/api.proto). */
@Slf4j
@Singleton
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class ApiRequestHandler {

    private static final String serverUrl = System.getProperty("flippingcopilot.api.host", "https://api.flippingcopilot.com");
    private static final String serverFeUrl = serverUrl.replace("api.", "");
    private static final MediaType PROTO_MEDIA_TYPE = MediaType.get("application/protobuf");
    private static final byte[] EMPTY_BODY = new byte[0];
    public static final String DEFAULT_COPILOT_PRICE_ERROR_MESSAGE = "Unable to fetch price copilot price (possible server update)";
    public static final String DEFAULT_PREMIUM_INSTANCE_ERROR_MESSAGE = "Error loading premium instance data (possible server update)";
    public static final String UNKNOWN_ERROR = "Unknown error";
    public static final int UNAUTHORIZED_CODE = 401;
    // dependencies
    private final OkHttpClient client;
    private final CopilotLoginRS copilotLoginRS;
    private final SuggestionPreferencesManager preferencesManager;
    private final ClientThread clientThread;
    private final MarketRS markets;

    @FunctionalInterface
    private interface CheckedResponseConsumer {
        void accept(Response response) throws Exception;
    }

    private Request.Builder unauthed(String path) {
        return new Request.Builder().url(serverUrl + path);
    }

    private Request.Builder authed(String jwtToken, String path) {
        return unauthed(path).addHeader("Authorization", "Bearer " + jwtToken);
    }

    private Request.Builder marketAuthed(String jwt, String path, Market market) {
        BooleanSupplier guard = markets.guard();
        return authed(jwt, market.path(path)).tag(Market.class, market)
                .tag(BooleanSupplier.class, () -> guard.getAsBoolean()
                        && market == markets.get()
                        && Objects.equals(jwt, copilotLoginRS.get().getJwtToken()));
    }

    private boolean current(Request request) {
        BooleanSupplier guard = request.tag(BooleanSupplier.class);
        return guard == null || guard.getAsBoolean();
    }

    private void invokeCurrent(Request request, Runnable callback) {
        clientThread.invoke(() -> { if (current(request)) callback.run(); });
    }

    private List<FlipV2> decodeFlips(Response response) throws IOException {
        List<FlipV2> flips = FlipV2.listDecodeProto(response.body().bytes());
        markFlips(flips, response.request().tag(Market.class));
        return flips;
    }

    private void markFlips(List<FlipV2> flips, Market market) {
        for (FlipV2 flip : flips) flip.setMarket(market);
    }

    private Request post(Request.Builder request, byte[] body) {
        return request.post(RequestBody.create(PROTO_MEDIA_TYPE, body)).build();
    }

    private Call timeoutCall(Request request, int seconds) {
        return client.newBuilder()
                // Overall timeout
                .callTimeout(seconds, TimeUnit.SECONDS)
                .build()
                .newCall(request);
    }

    // a null jwtToken means the request was the login attempt itself, which always clears the login on a 401
    private void clearLoginIfUnauthorized(Response response, String jwtToken) {
        if (response.code() != UNAUTHORIZED_CODE) {
            return;
        }
        if (jwtToken == null || Objects.equals(jwtToken, copilotLoginRS.get().getJwtToken())) {
            copilotLoginRS.clear();
        }
    }

    private void enqueue(Request request,
                         String jwtToken,
                         String label,
                         Consumer<HttpResponseException> onFailure,
                         CheckedResponseConsumer onSuccess) {
        enqueue(client.newCall(request), jwtToken, label, onFailure, onSuccess);
    }

    private void enqueue(Call call,
                         String jwtToken,
                         String label,
                         Consumer<HttpResponseException> onFailure,
                         CheckedResponseConsumer onSuccess) {
        call.enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                if (!current(call.request())) return;
                log.warn("{} failed", label, e);
                onFailure.accept(new HttpResponseException(-1, UNKNOWN_ERROR));
            }

            @Override
            public void onResponse(Call call, Response response) {
                if (!current(call.request())) { response.close(); return; }
                try {
                    if (!response.isSuccessful()) {
                        clearLoginIfUnauthorized(response, jwtToken);
                        String errorMessage = extractErrorMessage(response);
                        log.warn("{} failed status={} error={}", label, response.code(), errorMessage);
                        onFailure.accept(new HttpResponseException(response.code(), errorMessage));
                        return;
                    }
                    onSuccess.accept(response);
                } catch (Exception e) {
                    log.warn("error reading/parsing {} response", label, e);
                    onFailure.accept(new HttpResponseException(-1, UNKNOWN_ERROR));
                }
            }
        });
    }

    private Consumer<HttpResponseException> stringFailure(Consumer<String> onFailure) {
        return error -> onFailure.accept(error.getMessage());
    }

    private Consumer<HttpResponseException> runnableFailure(Runnable onFailure) {
        return ignored -> onFailure.run();
    }


    public void authenticate(String username, String password, Consumer<LoginResponse> successCallback, Consumer<String> failureCallback) {
        Request request = post(unauthed("/v2/login")
                .addHeader("Authorization", Credentials.basic(username, password)), EMPTY_BODY);

        enqueue(request, null, "login", stringFailure(failureCallback), response -> {
            if (response.body() == null) {
                throw new IOException("empty login response");
            }
            successCallback.accept(LoginResponse.decodeProto(response.body().bytes()));
        });
    }

    // the discord login handshake is served by the website, so it is outside the v2 contract
    public Call discordLoginAsync(Consumer<String> oathUrlConsumer,
                                  Consumer<LoginResponse> loginResponseConsumer,
                                  Consumer<HttpResponseException>  onFailure) {
        log.debug("sending request to login via discord");
        Request r = new Request.Builder()
                .url(serverFeUrl + "/v2/plugin-discord-login")
                .get().build();

        Call call = client.newBuilder()
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .callTimeout(0, TimeUnit.MILLISECONDS)
                .build()
                .newCall(r);

        call.enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                log.warn("login via discord call failed", e);
                clientThread.invoke(() -> onFailure.accept(new HttpResponseException(-1, UNKNOWN_ERROR)));
            }
            @Override
            public void onResponse(Call call, Response response) {
                try {
                    if (!response.isSuccessful()) {
                        if(response.code() == UNAUTHORIZED_CODE) {
                            copilotLoginRS.clear();
                        }
                        log.warn("login via discord call failed with http status code {}", response.code());
                        clientThread.invoke(() -> onFailure.accept(new HttpResponseException(response.code(), extractErrorMessage(response))));
                        return;
                    }
                    if (response.body() == null) {
                        throw new IOException("empty discord login response");
                    }
                    try(InputStream is = response.body().byteStream()) {
                        PluginDiscordLoginInitResponse initResponse = PluginDiscordLoginInitResponse.decodeProto(ProtoUtils.readFrame(is));
                        clientThread.invoke(() -> oathUrlConsumer.accept(initResponse.getUrl()));
                        LoginResponse loginResponse = LoginResponse.decodeDiscordLoginResult(ProtoUtils.readFrame(is));
                        if (loginResponse.getError() != null && !loginResponse.getError().isEmpty()) {
                            clientThread.invoke(() -> onFailure.accept(new HttpResponseException(-1, loginResponse.getError())));
                        } else {
                            clientThread.invoke(() -> loginResponseConsumer.accept(loginResponse));
                        }
                    }
                } catch (Exception e) {
                    log.warn("error reading/parsing discord login response body", e);
                    clientThread.invoke(() -> onFailure.accept(new HttpResponseException(-1, UNKNOWN_ERROR)));
                }
            }
        });

        return call;
    }

    public void getSuggestionAsync(byte[] status,
                                   Consumer<Suggestion> suggestionConsumer,
                                   Consumer<Data> graphDataConsumer,
                                   Consumer<HttpResponseException>  onFailure) {
        String jwtToken = copilotLoginRS.get().getJwtToken();
        Request request = post(marketAuthed(jwtToken, "/v3/suggestion", markets.get()), status);

        long startNanos = System.nanoTime();
        enqueue(request, jwtToken, "get suggestion",
                error -> invokeCurrent(request, () -> onFailure.accept(error)),
                response -> handleSuggestionResponse(response, startNanos, suggestionConsumer, graphDataConsumer));
    }

    private void handleSuggestionResponse(Response response, long startNanos, Consumer<Suggestion> suggestionConsumer, Consumer<Data> graphDataConsumer) throws IOException {
        if (response.body() == null) {
            throw new IOException("empty suggestion request response");
        }
        Suggestion s;
        int suggestionSize;
        int graphDataSize = 0;
        long suggestionNanos = -1;
        long graphDataNanos = -1;

        Data d = new Data();
        try(InputStream is = response.body().byteStream()) {
            byte[] suggestionBytes = ProtoUtils.readFrame(is);
            suggestionSize = suggestionBytes.length;
            s = Suggestion.decodeProto(suggestionBytes);
            suggestionNanos = System.nanoTime() - startNanos;
            invokeCurrent(response.request(), () -> suggestionConsumer.accept(s));

            try {
                byte[] graphDataBytes = ProtoUtils.readFrame(is);
                graphDataSize = graphDataBytes.length;
                if (graphDataBytes.length == 0) {
                    d.loadingErrorMessage = "No graph data loaded for this item.";
                } else {
                    d = Data.decodeProto(graphDataBytes);
                    graphDataNanos = System.nanoTime() - startNanos;
                }
            } catch (Exception e) {
                log.error("error reading graph data part of the suggestion response", e);
                d.loadingErrorMessage = "There was an issue loading the graph data for this item.";
            }
        }
        log.debug("suggestion response: suggestion size={}, graph data size={}, total time={}, suggestion received={}, graph data received={}",
                formatSize(suggestionSize), formatSize(graphDataSize),
                formatDuration(System.nanoTime() - startNanos), formatDuration(suggestionNanos), formatDuration(graphDataNanos));
        if (s != null && s.getType() == SuggestionType.WAIT){
            d.fromWaitSuggestion = true;
        }
        Data finalD = d;
        invokeCurrent(response.request(), () -> graphDataConsumer.accept(finalD));
    }

    public void sendTransactionsAsync(List<Transaction> transactions, long accountHash, String displayName, Market market, BiConsumer<Integer, List<FlipV2>> onSuccess, Consumer<HttpResponseException> onFailure) {
        log.debug("sending {} transactions for display name {}", transactions.size(), displayName);
        byte[] body = ProtoUtils.encodeMessage(out -> {
            for (Transaction transaction : transactions) {
                ProtoUtils.writeDelimitedMessageField(out, 1, transaction.encodeProto());
            }
            out.writeString(2, displayName);
            ProtoUtils.writeAccountHash(out, 3, accountHash);
        });
        Integer userId = copilotLoginRS.get().getUserId();
        String jwtToken = copilotLoginRS.get().getJwtToken();
        Request request = post(authed(jwtToken, market.path("/v2/profit-tracking/client-transactions")).tag(Market.class, market), body);

        enqueue(request, jwtToken, "sync transactions", onFailure,
                response -> onSuccess.accept(userId, decodeFlips(response)));
    }

    public void toggleItemPortfolioAsync(ToggleItemPortfolioRequest payload,
                                         BiConsumer<Integer, ToggleItemPortfolioResult> onSuccess,
                                         Consumer<HttpResponseException> onFailure) {
        Integer userId = copilotLoginRS.get().getUserId();
        String jwtToken = copilotLoginRS.get().getJwtToken();
        Request request = post(marketAuthed(jwtToken, "/v2/profit-tracking/toggle-item-portfolio", markets.get()), payload.encodeProto());

        enqueue(request, jwtToken, "toggle item portfolio account=" + payload.getAccountId() + " item=" + payload.getItemId(), onFailure,
                response -> onSuccess.accept(userId, ToggleItemPortfolioResult.decodeProto(response.body().bytes())));
    }

    // reads the protobuf error body every v2 endpoint replies with on failure
    private String extractErrorMessage(Response response) {
        if (response.body() != null) {
            try {
                ApiError error = ApiError.decodeProto(response.body().bytes());
                if (!error.getDisplayErr().isEmpty()) {
                    return error.getDisplayErr();
                }
            } catch (Exception e) {
                log.warn("failed reading/parsing error message from http {} response body", response.code(), e);
            }
        }
        return UNKNOWN_ERROR;
    }


    public void asyncGetVisualizeFlipData(UUID flipID, Market market, Consumer<VisualizeFlipResponse> onSuccess, Consumer<String> onFailure) {
        byte[] body = encodeUuidRequest(flipID);
        log.debug("requesting visualize data for flip {}", flipID);
        String jwtToken = copilotLoginRS.get().getJwtToken();
        Request request = post(marketAuthed(jwtToken, "/v2/profit-tracking/visualize-flip", market), body);

        enqueue(timeoutCall(request, 30), jwtToken, "visualize flip " + flipID, stringFailure(onFailure), response -> {
            VisualizeFlipResponse rsp = VisualizeFlipResponse.decodeProto(response.body().bytes());
            log.debug("visualize data received for flip {}", flipID);
            onSuccess.accept(rsp);
        });
    }

    public void asyncGetItemPriceWithGraphData(int itemId, long accountHash, String displayName, Consumer<ItemPrice> consumer, boolean includeGraphData) {
        byte[] body = ProtoUtils.encodeMessage(out -> {
            out.writeInt32(1, itemId);
            out.writeString(2, displayName);
            out.writeBool(3, preferencesManager.isF2pOnlyMode());
            out.writeDouble(4, preferencesManager.getTimeframe());
            out.writeBool(5, includeGraphData);
            ProtoUtils.writeAccountHash(out, 6, accountHash);
        });
        log.debug("requesting price graph data for item {}", itemId);
        String jwtToken = copilotLoginRS.get().getJwtToken();
        Request request = post(marketAuthed(jwtToken, "/v2/prices", markets.get()), body);

        Consumer<HttpResponseException> emitError = error -> {
            ItemPrice ip = new ItemPrice(0, 0, DEFAULT_COPILOT_PRICE_ERROR_MESSAGE, null);
            invokeCurrent(request, () -> consumer.accept(ip));
        };
        enqueue(timeoutCall(request, 30), jwtToken, "copilot price item=" + itemId, emitError, response -> {
            ItemPrice ip = ItemPrice.decodeProto(response.body().bytes());
            log.debug("price graph data received for item {}", itemId);
            invokeCurrent(request, () -> consumer.accept(ip));
        });
    }


    public void asyncUpdatePremiumInstances(Consumer<PremiumInstanceStatus> consumer, List<String> displayNames) {
        byte[] payload = ProtoUtils.encodeMessage(out -> {
            for (String displayName : displayNames) {
                out.writeString(1, displayName);
            }
        });
        String jwtToken = copilotLoginRS.get().getJwtToken();
        Request request = post(authed(jwtToken, "/v2/premium-instances/update-assignments"), payload);

        enqueuePremiumStatusRequest(request, jwtToken, "update premium instances", consumer);
    }

    public void asyncGetPremiumInstanceStatus(Consumer<PremiumInstanceStatus> consumer) {
        String jwtToken = copilotLoginRS.get().getJwtToken();
        Request request = authed(jwtToken, "/v2/premium-instances/status")
                .get()
                .build();

        enqueuePremiumStatusRequest(request, jwtToken, "get premium instance status", consumer);
    }

    private void enqueuePremiumStatusRequest(Request request,
                                             String jwtToken,
                                             String label,
                                             Consumer<PremiumInstanceStatus> consumer) {
        enqueue(request, jwtToken, label,
                error -> emitPremiumInstanceError(consumer),
                response -> {
                    PremiumInstanceStatus ip = PremiumInstanceStatus.decodeProto(response.body().bytes());
                    clientThread.invoke(() -> consumer.accept(ip));
                });
    }

    private void emitPremiumInstanceError(Consumer<PremiumInstanceStatus> consumer) {
        clientThread.invoke(() -> consumer.accept(PremiumInstanceStatus.ErrorInstance(DEFAULT_PREMIUM_INSTANCE_ERROR_MESSAGE)));
    }

    // v2 replies with the same ClientFlips list as its sibling endpoints, where v1 replied with the single deleted flip
    public void asyncDeleteFlip(FlipV2 flip, Consumer<List<FlipV2>> onSuccess, Runnable onFailure) {
        byte[] body = encodeUuidRequest(flip.getId());
        String jwtToken = copilotLoginRS.get().getJwtToken();

        Request request = post(marketAuthed(jwtToken, "/v2/profit-tracking/delete-flip", flip.getMarket()), body);

        enqueue(request, jwtToken, "delete flip " + flip.getId(), runnableFailure(onFailure),
                response -> onSuccess.accept(decodeFlips(response)));
    }

    public void asyncAddMissedSale(UUID flipId, Market market, long price, int quantity,
                                   BiConsumer<Integer, List<FlipV2>> onSuccess,
                                   Consumer<HttpResponseException> onFailure) {
        byte[] body = ProtoUtils.encodeMessage(out -> {
            out.writeByteArray(1, ProtoUtils.uuidToBytes(flipId));
            out.writeInt32(3, quantity);
            out.writeInt64(4, price);
        });
        postProtoExpectingFlips("/v2/profit-tracking/add-missed-sale", market, body,
                "add missed sale flip=" + flipId, onSuccess, onFailure);
    }

    public void asyncReviveGhostFlip(UUID flipId, Market market,
                                     BiConsumer<Integer, List<FlipV2>> onSuccess,
                                     Consumer<HttpResponseException> onFailure) {
        byte[] body = encodeUuidRequest(flipId);
        postProtoExpectingFlips("/v2/profit-tracking/revive-ghost-flip", market, body,
                "revive ghost flip=" + flipId, onSuccess, onFailure);
    }

    private void postProtoExpectingFlips(String path, Market market, byte[] body, String logLabel,
                                         BiConsumer<Integer, List<FlipV2>> onSuccess,
                                         Consumer<HttpResponseException> onFailure) {
        Integer userId = copilotLoginRS.get().getUserId();
        String jwtToken = copilotLoginRS.get().getJwtToken();
        Request request = post(marketAuthed(jwtToken, path, market), body);

        enqueue(request, jwtToken, logLabel, onFailure,
                response -> onSuccess.accept(userId, decodeFlips(response)));
    }

    public void asyncClearAccountPortfolio(int accountId,
                                             BiConsumer<Integer, ToggleItemPortfolioResult> onSuccess,
                                             Consumer<HttpResponseException> onFailure) {
        byte[] body = encodeAccountRequest(accountId);
        Integer userId = copilotLoginRS.get().getUserId();
        String jwtToken = copilotLoginRS.get().getJwtToken();

        Request request = post(marketAuthed(jwtToken, "/v2/profit-tracking/clear-account-portfolio", markets.get()), body);

        enqueue(request, jwtToken, "clear account portfolio account=" + accountId, onFailure,
                response -> onSuccess.accept(userId, ToggleItemPortfolioResult.decodeProto(response.body().bytes())));
    }

    public void asyncDeleteAccount(int accountId, Runnable onSuccess, Runnable onFailure) {
        byte[] body = encodeAccountRequest(accountId);
        String jwtToken = copilotLoginRS.get().getJwtToken();

        Request request = post(authed(jwtToken, "/v2/profit-tracking/delete-account"), body);

        enqueue(request, jwtToken, "delete account " + accountId, runnableFailure(onFailure),
                response -> onSuccess.run());
    }

    public void asyncLoadAccounts(Consumer<Map<String, Map<String, Integer>>> onSuccess, Consumer<String> onFailure) {
        String jwtToken = copilotLoginRS.get().getJwtToken();
        Request request = authed(jwtToken, "/v2/profit-tracking/rs-account-names")
                .get()
                .build();

        enqueue(request, jwtToken, "load user display names", stringFailure(onFailure), response -> {
            byte[] responseBody = response.body() != null ? response.body().bytes() : new byte[0];
            onSuccess.accept(decodeRsAccountNames(responseBody));
        });
    }

    public void asyncLoadFlips(Market market, Map<Integer, Integer> accountIdTime, BiConsumer<Integer, FlipsDeltaResult> onSuccess, Consumer<String> onFailure) {
        Integer userId = copilotLoginRS.get().getUserId();
        String jwtToken = copilotLoginRS.get().getJwtToken();
        DataDeltaRequest body = new DataDeltaRequest(accountIdTime);

        Request request = post(authed(jwtToken, market.path("/v2/profit-tracking/client-flips-delta")).tag(Market.class, market), body.encodeProto());

        enqueue(request, jwtToken, "load flips", stringFailure(onFailure),
                response -> {
                    FlipsDeltaResult result = FlipsDeltaResult.decodeProto(response.body().bytes());
                    markFlips(result.flips, market);
                    onSuccess.accept(userId, result);
                });
    }

    public void asyncLoadTransactionsData(long accountHash, String displayName, Consumer<byte[]> onSuccess, Consumer<String> onFailure) {
        String jwtToken = copilotLoginRS.get().getJwtToken();
        AccountClientTransactionsRequest body = new AccountClientTransactionsRequest(0, 0, displayName, accountHash);

        Request request = post(marketAuthed(jwtToken, "/v2/profit-tracking/account-client-transactions", markets.get()), body.encodeProto());

        enqueue(request, jwtToken, "load transactions", stringFailure(onFailure), response -> {
            onSuccess.accept(AckedTransaction.listDecodeProto(response.body().bytes()));
        });
    }

    // the response is a long-lived stream of length-prefixed DumpAlert frames, so it is handed to the caller open
    public Call asyncConsumeDumpAlerts(long accountHash, String displayName, Market market, Consumer<Response> onSuccess, Consumer<HttpResponseException> onFailure) {
        String jwtToken = copilotLoginRS.get().getJwtToken();
        byte[] body = ProtoUtils.encodeMessage(out -> {
            out.writeString(1, displayName);
            ProtoUtils.writeAccountHash(out, 2, accountHash);
            out.writeInt32(3, AccountStatus.CLIENT_VERSION);
        });
        Request request = post(authed(jwtToken, market.path("/v2/dump-alerts")), body);

        Call call = client.newBuilder()
                .readTimeout(10, TimeUnit.SECONDS)
                .callTimeout(0, TimeUnit.MILLISECONDS)
                .build()
                .newCall(request);

        call.enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                log.warn("error consuming dump alerts", e);
                onFailure.accept(new HttpResponseException(-1, UNKNOWN_ERROR));
            }

            @Override
            public void onResponse(Call call, Response response) {
                if (!response.isSuccessful()) {
                    clearLoginIfUnauthorized(response, jwtToken);
                    String errorMessage = extractErrorMessage(response);
                    response.close();
                    onFailure.accept(new HttpResponseException(response.code(), errorMessage));
                    return;
                }
                if (response.body() == null) {
                    response.close();
                    onFailure.accept(new HttpResponseException(-1, UNKNOWN_ERROR));
                    return;
                }
                onSuccess.accept(response);
            }
        });

        return call;
    }

    private static byte[] encodeUuidRequest(UUID id) {
        return ProtoUtils.encodeMessage(out -> out.writeByteArray(1, ProtoUtils.uuidToBytes(id)));
    }

    private static byte[] encodeAccountRequest(int accountId) {
        return ProtoUtils.encodeMessage(out -> out.writeInt32(1, accountId));
    }

    static Map<String, Map<String, Integer>> decodeRsAccountNames(byte[] bytes) throws IOException {
        Map<String, Map<String, Integer>> names = new HashMap<>();
        CodedInputStream input = CodedInputStream.newInstance(bytes);
        while (!input.isAtEnd()) {
            int tag = input.readTag();
            if (tag == 0) break;
            int field = WireFormat.getTagFieldNumber(tag);
            if (field != 2) { input.skipField(tag); continue; }
            int limit = input.pushLimit(input.readRawVarint32());
            int id = 0;
            String name = "", game = "";
            while (!input.isAtEnd()) {
                int entry = input.readTag();
                if (entry == 0) break;
                switch (WireFormat.getTagFieldNumber(entry)) {
                    case 1: id = input.readInt32(); break;
                    case 2: name = input.readString(); break;
                    case 3: game = input.readString(); break;
                    default: input.skipField(entry);
                }
            }
            input.popLimit(limit);
            names.computeIfAbsent(game, key -> new HashMap<>()).put(name, id);
        }
        return names;
    }


    public void asyncOrphanTransaction(AckedTransaction transaction, BiConsumer<Integer, List<FlipV2>> onSuccess, Runnable onFailure) {
        asyncModifyTransaction("/v2/profit-tracking/orphan-transaction", "orphaning transaction", transaction, onSuccess, onFailure);
    }

    public void asyncDeleteTransaction(AckedTransaction transaction, BiConsumer<Integer, List<FlipV2>> onSuccess, Runnable onFailure) {
        asyncModifyTransaction("/v2/profit-tracking/delete-transaction", "delete transaction", transaction, onSuccess, onFailure);
    }

    private void asyncModifyTransaction(String path,
                                        String label,
                                        AckedTransaction transaction,
                                        BiConsumer<Integer, List<FlipV2>> onSuccess,
                                        Runnable onFailure) {
        byte[] body = ProtoUtils.encodeMessage(out -> {
            out.writeByteArray(1, ProtoUtils.uuidToBytes(transaction.getId()));
            out.writeInt32(2, transaction.getAccountId());
        });
        Integer userId = copilotLoginRS.get().getUserId();
        String jwtToken = copilotLoginRS.get().getJwtToken();
        Request request = post(marketAuthed(jwtToken, path, markets.get()), body);

        enqueue(request, jwtToken, label + " " + transaction.getId(), runnableFailure(onFailure),
                response -> onSuccess.accept(userId, decodeFlips(response)));
    }

}
