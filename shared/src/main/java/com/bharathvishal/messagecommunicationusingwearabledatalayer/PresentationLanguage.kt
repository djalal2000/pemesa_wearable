package com.bharathvishal.messagecommunicationusingwearabledatalayer

/** UI-only language exchange. Neither labels nor collection configuration are changed. */
internal fun validPresentationLanguage(value: String): String? = value.takeIf { it == "en" || it == "fr" }

internal fun languageFromConnectionPing(payload: String): String? =
    if (payload.startsWith("AppOpenWearable:")) validPresentationLanguage(payload.substringAfter(':')) else null

private val frenchActivityLabels = mapOf(
        "Measure temperature" to "Prendre la température",
        "Inject medication" to "Injecter un médicament",
        "Apply dressing" to "Poser un pansement",
        "Take blood pressure" to "Prendre la tension artérielle",
        "Activity 1" to "Activité 1",
        "Activity 2" to "Activité 2",
        "Activity 3" to "Activité 3",
        "Activity 4" to "Activité 4",
        "Activity 5" to "Activité 5",
        "Activity 6" to "Activité 6",
        "Bed-to-bed transfer" to "Transfert lit à lit",
        "Bed-to-chair transfer" to "Transfert lit à fauteuil",
        "Toilet assistance" to "Aide à la toilette",
        "Bed making" to "Réfection du lit",
        "Office work" to "Travail de bureau",
        "Bed bathing" to "Toilette au lit",
        "Bathroom bathing" to "Toilette en salle de bain",
        "Rest break" to "Pause",
        "Wheelchair transfer" to "Transfert en fauteuil roulant",
        "Bed preparation" to "Préparation du lit",
        "Deliver food" to "Distribution des repas",
        "Waste collection" to "Collecte des déchets",
        "Climbing the stairs" to "Monter les escaliers",
        "Room cleaning" to "Nettoyage de la chambre",
        "Floor cleaning" to "Nettoyage du sol",
        "Meal distribution" to "Distribution des repas",
        "Medication storage" to "Rangement des médicaments",
        "Unlabeled activity" to "Activité non annotée"
)

internal fun displayActivityLabel(value: String, language: String): String =
    if (language == "fr") frenchActivityLabels[value] ?: value else value
