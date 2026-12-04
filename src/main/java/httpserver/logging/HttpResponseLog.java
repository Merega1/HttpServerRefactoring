package httpserver.logging;

import httpserver.http.HttpResponse;

import java.util.UUID;

public class HttpResponseLog {
    private String responseId;
    private String requestId;
    private String clientIpAddresse;
    private long processingTime;
    private HttpResponse httpResponse;
    private int resoureceSize;

    public HttpResponseLog(String requestId, String clientIpAddresse, long processingTime, HttpResponse httpResponse) {
        this.responseId = UUID.randomUUID().toString();
        this.requestId = requestId;
        this.clientIpAddresse = clientIpAddresse;
        this.processingTime = processingTime;
        this.httpResponse = httpResponse;
        this.resoureceSize = httpResponse.body().length();
    }

    public HttpResponseLog() {

    }

    public String getResponseId() {
        return responseId;
    }

    public int getResoureceSize() {
        return resoureceSize;
    }

    public HttpResponse getHttpResponse() {
        return httpResponse;
    }

    public long getProcessingTime() {
        return processingTime;
    }

    public String getClientIpAddresse() {
        return clientIpAddresse;
    }

    public String getRequestId() {
        return requestId;
    }
}
