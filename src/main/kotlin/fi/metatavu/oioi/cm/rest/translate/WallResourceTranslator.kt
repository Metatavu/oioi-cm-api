package fi.metatavu.oioi.cm.rest.translate

import fi.metatavu.oioi.cm.model.WallResource
import fi.metatavu.oioi.cm.persistence.model.Resource
import fi.metatavu.oioi.cm.resources.ResourceController
import fi.metatavu.oioi.cm.resources.ResourceTree
import javax.enterprise.context.ApplicationScoped
import javax.inject.Inject

/**
 * Translator for WallResource
 *
 * @author Antti Leppä
 * @author Heikki Kurhinen
 */
@ApplicationScoped
class WallResourceTranslator : AbstractTranslator<Resource?, WallResource?>() {

    @Inject
    lateinit var resourceController: ResourceController

    override fun translate(entity: Resource?): WallResource? {
        return translate(entity = entity, applicationName = entity?.name)
    }

    /**
     * Translates wall resource
     *
     * @param entity resource entity
     * @param applicationName application name
     * @return translated wall resource
     */
    fun translate(entity: Resource?, applicationName: String?): WallResource? {
        entity ?: return null
        applicationName ?: return null

        val tree = resourceController.loadResourceTree(root = entity)
        return translate(tree = tree, entity = entity, applicationName = applicationName)
    }

    /**
     * Translates wall resource of a loaded resource tree and, recursively, its children
     *
     * @param tree loaded resource tree
     * @param entity resource entity
     * @param applicationName application name
     * @return translated wall resource
     */
    private fun translate(tree: ResourceTree, entity: Resource, applicationName: String?): WallResource? {
        applicationName ?: return null

        val resourceStyles = tree.getStyles(entity)
        val resourceProperties = tree.getProperties(entity)

        val modifiedAt = resourceStyles.mapNotNull { it.modifiedAt }
            .plus(resourceProperties.mapNotNull{ it.modifiedAt })
            .plus(entity.modifiedAt!!)
            .maxOf { it }

        val children = tree.getChildren(entity)
            .mapNotNull { child -> translate(tree = tree, entity = child, applicationName = child.name) }

        return WallResource(
            slug = entity.slug!!,
            children = children,
            data = entity.data,
            name = applicationName,
            properties = resourceProperties.associate { it.key!! to it.value!! },
            styles = resourceStyles.associate { it.key!! to it.value!! },
            type = entity.type!!,
            modifiedAt = modifiedAt
        )
    }

}