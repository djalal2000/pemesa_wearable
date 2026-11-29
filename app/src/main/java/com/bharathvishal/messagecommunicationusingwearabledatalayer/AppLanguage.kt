package com.bharathvishal.messagecommunicationusingwearabledatalayer

import android.content.Context

// Localize interface text without changing protocol values or recorded data.
internal object AppLanguage {
    private const val PREFS = "app_language"
    private const val KEY = "language"
    const val ENGLISH = "English"
    const val FRENCH = "French"

    fun get(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, ENGLISH) ?: ENGLISH

    fun set(context: Context, language: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, language).apply()
    }

    fun wireLanguage(context: Context): String = if (get(context) == FRENCH) "fr" else "en"

    fun languageName(language: String): String =
        if (language == FRENCH) "Français" else "English"

    fun translate(language: String, english: String): String =
        if (language == FRENCH) french[english] ?: displayActivityLabel(english, "fr") else english

    private val french = mapOf(
        "Selected language:" to "Langue sélectionnée :",
        "Select Language" to "Choisir la langue",
        "Confirm" to "Confirmer",
        "Cancel" to "Annuler",
        "Smartwatch" to "Montre connectée",
        "Settings" to "Paramètres",
        "Rename activity labels" to "Renommer les étiquettes d’activité",
        "Restore default labels" to "Rétablir les étiquettes par défaut",
        "Restore the default activity labels for this profession?" to "Rétablir les étiquettes par défaut de ce métier ?",
        "Rename label" to "Renommer l’étiquette",
        "Save" to "Enregistrer",
        "Enter a label" to "Saisissez une étiquette",
        "Do not use commas or colons" to "N’utilisez ni virgule ni deux-points",
        "This label already exists" to "Cette étiquette existe déjà",
        "About" to "À propos",
        "Exit" to "Quitter",
        "Connected Watches" to "Montres connectées",
        "No connected watches" to "Aucune montre connectée",
        "Select a profession" to "Choisir un métier",
        "Refresh" to "Actualiser",
        "Clear form" to "Effacer le formulaire",
        "RN - Registered Nurse" to "RN - Infirmier / Infirmière",
        "AS - Certified Nursing Assistant" to "AS - Aide-soignant / Aide-soignante",
        "ASH - Environmental Services worker" to "ASH - Agent des services hospitaliers",
        "Connection status" to "Statut de la connexion",
        "Start Recording" to "Démarrer l’enregistrement",
        "Stop Recording" to "Arrêter l’enregistrement",
        "◯ Unlabeled Activity" to "◯ Activité non annotée",
        "Fatigue Level:" to "Niveau de fatigue :",
        "⏸ Pause" to "⏸ Pause",
        "▶ Resume" to "▶ Reprendre",
        "Recording stopped" to "Enregistrement arrêté",
        "Recording started" to "Enregistrement démarré",
        "Please start recording before setting the Activity." to "Démarrez l’enregistrement avant de définir l’activité.",
        "No recording in progress." to "Aucun enregistrement en cours.",
        "Recording paused" to "Enregistrement mis en pause",
        "Recording resumed" to "Enregistrement repris",
        "Start recording before choosing a Activity." to "Démarrez l’enregistrement avant de choisir une activité.",
        "Current Activity:" to "Activité actuelle :",
        "Towards healthier workplaces" to "Pour des lieux de travail plus sains"
    )
}

internal fun Context.localized(english: String): String =
    AppLanguage.translate(AppLanguage.get(this), english)
