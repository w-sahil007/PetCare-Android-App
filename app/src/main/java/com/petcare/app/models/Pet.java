package com.petcare.app.models;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * A single pet profile. Kept as a plain data holder so it maps cleanly
 * onto a Firestore document (Firestore reads/writes POJOs like this
 * automatically as long as there's a no-arg constructor and getters/setters).
 */
public class Pet implements Serializable {

    /** No longer enforced in the UI (a pet now has a single photo, picked
     *  via PetProfileFragment), kept only so any older saved pet with more
     *  than one photo doesn't break - getMainPhoto() just uses photos.get(0). */
    public static final int MAX_PHOTOS = 4;

    private String id;          // Firestore document id, filled in after saving
    private String ownerId;     // uid of the user who owns this pet
    private String name;
    private String species;
    private String breed;
    private String age;
    private String weight;
    private String dietaryPreferences;
    private String allergies;
    private String vaccinationHistory;
    private String favouriteToys;
    private String notes;
    private List<String> photos = new ArrayList<>(); // compressed JPEGs, base64-encoded, up to MAX_PHOTOS

    public Pet() {
        // required by Firestore for automatic deserialisation
    }

    public Pet(String ownerId, String name, String species, String breed, String age,
                String weight, String dietaryPreferences, String allergies,
                String vaccinationHistory, String favouriteToys, String notes) {
        this.ownerId = ownerId;
        this.name = name;
        this.species = species;
        this.breed = breed;
        this.age = age;
        this.weight = weight;
        this.dietaryPreferences = dietaryPreferences;
        this.allergies = allergies;
        this.vaccinationHistory = vaccinationHistory;
        this.favouriteToys = favouriteToys;
        this.notes = notes;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getOwnerId() { return ownerId; }
    public void setOwnerId(String ownerId) { this.ownerId = ownerId; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getSpecies() { return species; }
    public void setSpecies(String species) { this.species = species; }

    public String getBreed() { return breed; }
    public void setBreed(String breed) { this.breed = breed; }

    public String getAge() { return age; }
    public void setAge(String age) { this.age = age; }

    public String getWeight() { return weight; }
    public void setWeight(String weight) { this.weight = weight; }

    public String getDietaryPreferences() { return dietaryPreferences; }
    public void setDietaryPreferences(String dietaryPreferences) { this.dietaryPreferences = dietaryPreferences; }

    public String getAllergies() { return allergies; }
    public void setAllergies(String allergies) { this.allergies = allergies; }

    public String getVaccinationHistory() { return vaccinationHistory; }
    public void setVaccinationHistory(String vaccinationHistory) { this.vaccinationHistory = vaccinationHistory; }

    public String getFavouriteToys() { return favouriteToys; }
    public void setFavouriteToys(String favouriteToys) { this.favouriteToys = favouriteToys; }

    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }

    public List<String> getPhotos() { return photos; }
    public void setPhotos(List<String> photos) { this.photos = photos != null ? photos : new ArrayList<>(); }

    /** The photo shown as the pet's avatar everywhere (lists, cards) - simply the first one added. */
    public String getMainPhoto() {
        return photos.isEmpty() ? null : photos.get(0);
    }
}
