package app.openthermalprint.core.data

/** Public links for the community catalogs and their submission forms. */
object CatalogLinks {
    const val PLUGINS_REPOSITORY = "https://github.com/OLEGator-Screb/OpenThermalPrint-plugins"
    const val LABELS_REPOSITORY = "https://github.com/OLEGator-Screb/OpenThermalPrint-labels"

    const val PLUGIN_SUBMISSION_FORM =
        "$PLUGINS_REPOSITORY/issues/new?template=submit-plugin.yml"
    const val LABEL_SUBMISSION_FORM =
        "$LABELS_REPOSITORY/issues/new?template=submit-label.yml"

    /** Raw repository roots read by the bundled catalog sources. */
    const val DEFAULT_PLUGINS_REPOSITORY_URL =
        "https://raw.githubusercontent.com/OLEGator-Screb/OpenThermalPrint-plugins/main/"
    const val DEFAULT_LABELS_REPOSITORY_URL =
        "https://raw.githubusercontent.com/OLEGator-Screb/OpenThermalPrint-labels/main/"
}
