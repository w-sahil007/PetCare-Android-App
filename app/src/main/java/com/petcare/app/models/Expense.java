package com.petcare.app.models;

import java.io.Serializable;

/** A single logged expense against a pet (food, grooming, vet visit, etc). */
public class Expense implements Serializable {

    private String id;
    private String petId;
    private String category;
    private double amount;
    private String note;
    private long date;

    public Expense() {
        // required by Firestore
    }

    public Expense(String petId, String category, double amount, String note) {
        this.petId = petId;
        this.category = category;
        this.amount = amount;
        this.note = note;
        this.date = System.currentTimeMillis();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getPetId() { return petId; }
    public void setPetId(String petId) { this.petId = petId; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public double getAmount() { return amount; }
    public void setAmount(double amount) { this.amount = amount; }

    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }

    public long getDate() { return date; }
    public void setDate(long date) { this.date = date; }
}
