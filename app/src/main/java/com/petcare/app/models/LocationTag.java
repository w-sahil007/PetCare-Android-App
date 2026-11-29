package com.petcare.app.models;

import java.io.Serializable;

/**
 * A saved place for the geotagging feature - a vet clinic, groomer,
 * park, supply store or shelter, pinned on the map.
 */
public class LocationTag implements Serializable {

    private String id;
    private String ownerId;
    private String name;
    private String type; // Vet, Groomer, Park, Store, Shelter
    private double latitude;
    private double longitude;

    public LocationTag() {
        // required by Firestore
    }

    public LocationTag(String ownerId, String name, String type, double latitude, double longitude) {
        this.ownerId = ownerId;
        this.name = name;
        this.type = type;
        this.latitude = latitude;
        this.longitude = longitude;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getOwnerId() { return ownerId; }
    public void setOwnerId(String ownerId) { this.ownerId = ownerId; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }

    public double getLatitude() { return latitude; }
    public void setLatitude(double latitude) { this.latitude = latitude; }

    public double getLongitude() { return longitude; }
    public void setLongitude(double longitude) { this.longitude = longitude; }
}
