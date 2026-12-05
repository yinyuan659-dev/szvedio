package com.example.aidevicecontrol.ws;

import java.util.Map;

public class Envelope {
    private String id;
    private String deviceId;
    private String type;
    private Map<String, Object> payload;
    private long ts;

    public Envelope() {}
    public Envelope(String id, String deviceId, String type, Map<String,Object> payload, long ts){
        this.id=id; this.deviceId=deviceId; this.type=type; this.payload=payload; this.ts=ts;
    }
    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public Map<String, Object> getPayload() { return payload; }
    public void setPayload(Map<String, Object> payload) { this.payload = payload; }
    public long getTs() { return ts; }
    public void setTs(long ts) { this.ts = ts; }
}
