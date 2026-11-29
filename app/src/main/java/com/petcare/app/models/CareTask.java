package com.petcare.app.models;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * One item on a pet's care checklist - a feeding, a grooming session,
 * a medication reminder, and so on.
 */
public class CareTask implements Serializable {

    private String id;
    private String petId;
    private String category;   // Feeding, Exercise, Grooming, Medication, Healthcare
    private String title;
    private String schedule;   // free text, e.g. "Daily, 8:00 AM"
    private String notes;
    private List<String> supplies = new ArrayList<>(); // e.g. ["Leash", "Treats", "Rabies vaccine"]
    private String photoBase64;       // optional, single photo for the routine - reuses ImageUtils
    private String locationId;        // optional link to a saved LocationTag (geotagging feature)
    private boolean completed;
    private long createdAt;

    public CareTask() {
        // required by Firestore
    }

    public CareTask(String petId, String category, String title, String schedule, String notes) {
        this.petId = petId;
        this.category = category;
        this.title = title;
        this.schedule = schedule;
        this.notes = notes;
        this.completed = false;
        this.createdAt = System.currentTimeMillis();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getPetId() { return petId; }
    public void setPetId(String petId) { this.petId = petId; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getSchedule() { return schedule; }
    public void setSchedule(String schedule) { this.schedule = schedule; }

    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }

    public boolean isCompleted() { return completed; }
    public void setCompleted(boolean completed) { this.completed = completed; }

    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }

    public List<String> getSupplies() { return supplies; }
    public void setSupplies(List<String> supplies) { this.supplies = supplies != null ? supplies : new ArrayList<>(); }

    public String getPhotoBase64() { return photoBase64; }
    public void setPhotoBase64(String photoBase64) { this.photoBase64 = photoBase64; }

    public String getLocationId() { return locationId; }
    public void setLocationId(String locationId) { this.locationId = locationId; }
}
