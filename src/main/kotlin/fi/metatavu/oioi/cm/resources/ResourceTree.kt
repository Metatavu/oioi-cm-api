package fi.metatavu.oioi.cm.resources

import fi.metatavu.oioi.cm.persistence.model.Resource
import fi.metatavu.oioi.cm.persistence.model.ResourceProperty
import fi.metatavu.oioi.cm.persistence.model.ResourceStyle
import java.util.*

/**
 * In-memory snapshot of a resource and all of its descendants, with their properties and styles.
 *
 * Loaded with a handful of bulk queries (see ResourceController.loadResourceTree), so walking
 * the tree does not cost database round trips per resource.
 *
 * @param root root resource of the tree
 * @param resources all resources of the tree in breadth-first order, root first
 * @param childrenByParentId children of each resource, ordered by order number
 * @param propertiesByResourceId properties of each resource
 * @param stylesByResourceId styles of each resource
 */
class ResourceTree(
    val root: Resource,
    val resources: List<Resource>,
    private val childrenByParentId: Map<UUID, List<Resource>>,
    private val propertiesByResourceId: Map<UUID, List<ResourceProperty>>,
    private val stylesByResourceId: Map<UUID, List<ResourceStyle>>
) {

    /**
     * Returns children of given resource ordered by order number
     *
     * @param resource resource
     * @return children
     */
    fun getChildren(resource: Resource): List<Resource> {
        return childrenByParentId[resource.id] ?: emptyList()
    }

    /**
     * Returns properties of given resource
     *
     * @param resource resource
     * @return properties
     */
    fun getProperties(resource: Resource): List<ResourceProperty> {
        return propertiesByResourceId[resource.id] ?: emptyList()
    }

    /**
     * Returns styles of given resource
     *
     * @param resource resource
     * @return styles
     */
    fun getStyles(resource: Resource): List<ResourceStyle> {
        return stylesByResourceId[resource.id] ?: emptyList()
    }

}
