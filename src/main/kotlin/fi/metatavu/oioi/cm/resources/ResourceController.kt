package fi.metatavu.oioi.cm.resources

import fi.metatavu.oioi.cm.authz.ResourceScope
import fi.metatavu.oioi.cm.copy.CopyException
import fi.metatavu.oioi.cm.lock.ResourceLockController
import fi.metatavu.oioi.cm.model.KeyValueProperty
import fi.metatavu.oioi.cm.model.ResourceType
import fi.metatavu.oioi.cm.persistence.dao.ApplicationDAO
import fi.metatavu.oioi.cm.persistence.dao.ResourceDAO
import fi.metatavu.oioi.cm.persistence.dao.ResourcePropertyDAO
import fi.metatavu.oioi.cm.persistence.dao.ResourceStyleDAO
import fi.metatavu.oioi.cm.persistence.model.*
import org.eclipse.microprofile.config.inject.ConfigProperty
import org.keycloak.authorization.client.AuthzClient
import org.keycloak.representations.idm.authorization.ResourceRepresentation
import org.keycloak.representations.idm.authorization.ScopeRepresentation
import org.slf4j.Logger
import java.util.*
import java.util.stream.Collectors
import javax.enterprise.context.ApplicationScoped
import javax.inject.Inject

/**
 * Controller for Resource
 *
 * @author Antti Leppä
 */
@ApplicationScoped
class ResourceController {

    companion object {
        private val protectedResourceScopes = Arrays.stream(ResourceScope.values())
            .map { obj: ResourceScope -> obj.scope }
            .map { name: String? -> ScopeRepresentation(name) }
            .collect(Collectors.toSet())
    }

    @Inject
    lateinit var logger: Logger

    @Inject
    lateinit var resourceDAO: ResourceDAO

    @Inject
    lateinit var resourcePropertyDAO: ResourcePropertyDAO

    @Inject
    lateinit var resourceStyleDAO: ResourceStyleDAO

    @Inject
    lateinit var applicationDAO: ApplicationDAO

    @Inject
    lateinit var resourceLockController: ResourceLockController

    @Inject
    @ConfigProperty(name = "oioi.resources.create-authz-resources", defaultValue = "false")
    var createAuthzResources: Boolean = false

    /**
     * Maximum number of ids in a single IN query when loading resource trees.
     * Tests set this very low so that every tree operation crosses chunk boundaries.
     */
    @Inject
    @ConfigProperty(name = "oioi.resources.tree-query-chunk-size", defaultValue = "500")
    var treeQueryChunkSize: Int = 500

    /**
     * Create resource
     *
     * @param authzClient authzClient
     * @param customer customer
     * @param device device
     * @param application application
     * @param parent parent
     * @param data data
     * @param name name
     * @param slug slug
     * @param type type
     * @param properties properties
     * @param styles styles
     * @param creatorId creator id
     * @return created resource
     */
    fun createResource(
        authzClient: AuthzClient,
        customer: Customer,
        device: Device,
        application: Application,
        orderNumber: Int?,
        parent: Resource?,
        data: String?,
        name: String?,
        slug: String?,
        type: ResourceType?,
        properties: List<KeyValueProperty>,
        styles: List<KeyValueProperty>,
        creatorId: UUID,
        createAuthzResource: Boolean = createAuthzResources
    ): Resource {
        val resourceId = UUID.randomUUID()
        val keycloakResourceId = if (createAuthzResource) {
            createProtectedResource(authzClient, customer.id!!, device.id!!, application.id!!, resourceId, creatorId)
        } else {
            null
        }

        val resource = resourceDAO.create(
            id = resourceId,
            orderNumber = orderNumber,
            data = data,
            keycloakResourceId = keycloakResourceId,
            name = name,
            parent = parent,
            slug = slug,
            type = type,
            creatorId = creatorId,
            lastModifierId = creatorId
        )

        setResourceProperties(resource, properties, creatorId)
        setResourceStyles(resource, styles, creatorId)

        return resource
    }

    /**
     * Creates root resource
     *
     * @param authzClient authzClient
     * @param customer customer
     * @param device device
     * @param applicationId application id
     * @param orderNumber order number
     * @param parent parent
     * @param data data
     * @param name name
     * @param slug slug
     * @param type type
     * @param creatorId creator id
     * @return created resource
     */
    fun createRootResource(
        authzClient: AuthzClient,
        customer: Customer,
        device: Device,
        applicationId: UUID,
        orderNumber: Int = 0,
        parent: Resource? = null,
        data: String? = null,
        name: String?,
        slug: String? = "[root]",
        type: ResourceType? = ResourceType.ROOT,
        creatorId: UUID
    ): Resource {
        val id = UUID.randomUUID()
        val keycloakResourceId = if (createAuthzResources) {
            createProtectedResource(
                authzClient = authzClient,
                resourceId = id,
                customerId = customer.id!!,
                deviceId = device.id!!,
                applicationId = applicationId,
                userId = creatorId
            )
        } else {
            null
        }

        return resourceDAO.create(
            id = id,
            orderNumber = orderNumber,
            data = data,
            keycloakResourceId = keycloakResourceId,
            name = name,
            parent = parent,
            slug = slug,
            type = type,
            creatorId = creatorId,
            lastModifierId = creatorId
        )
    }

    /**
     * Creates default content version resource
     *
     * @param authzClient authzClient
     * @param customer customer
     * @param device device
     * @param applicationId application id
     * @param orderNumber order number
     * @param parent parent
     * @param data data
     * @param name name
     * @param slug slug
     * @param type type
     * @param creatorId creator id
     * @return created resource
     */
    fun createDefaultContentVersionResource(
        authzClient: AuthzClient,
        customer: Customer,
        device: Device,
        applicationId: UUID,
        orderNumber: Int = 0,
        parent: Resource?,
        data: String? = null,
        name: String? = "1",
        slug: String? = "1",
        type: ResourceType? = ResourceType.CONTENT_VERSION,
        creatorId: UUID
    ): Resource {
        val id = UUID.randomUUID()
        val keycloakResourceId = if (createAuthzResources) {
            createProtectedResource(
                authzClient = authzClient,
                resourceId = id,
                customerId = customer.id!!,
                deviceId = device.id!!,
                applicationId = applicationId,
                userId = creatorId
            )
        } else {
            null
        }

        return resourceDAO.create(
            id = id,
            orderNumber = orderNumber,
            data = data,
            keycloakResourceId = keycloakResourceId,
            name = name,
            parent = parent,
            slug = slug,
            type = type,
            creatorId = creatorId,
            lastModifierId = creatorId
        )
    }

    /**
     * Copies resource and child resources recursively
     *
     * @param authzClient authzClient
     * @param source source
     * @param targetApplication target application
     * @param targetParent new parent
     * @param creatorId creator id
     * @return copied resource
     **/
    fun copyResource(
        authzClient: AuthzClient,
        targetApplication: Application,
        source: Resource,
        targetParent: Resource,
        creatorId: UUID,
        createAuthzResource: Boolean = true
    ): Resource? {
        if (source.parent?.type != targetParent.type) {
            throw CopyException("Cannot copy from source parent with ${source.parent?.type} to target parent with type ${targetParent.type}")
        }

        val sameParent = source.parent?.id == targetParent.id

        val slug = if (sameParent) getUniqueSlug(
            desiredSlug = source.slug ?: "",
            parent = targetParent
        ) else source.slug

        val name = if (sameParent) getUniqueName(
            desiredName = source.name ?: "",
            parent = targetParent
        ) else source.name

        // Load the whole source tree up front. Querying between the inserts below would make Hibernate
        // auto-flush and dirty check the growing persistence context for every copied resource.
        val sourceTree = loadResourceTree(root = source)

        return copyTreeResource(
            authzClient = authzClient,
            targetApplication = targetApplication,
            sourceTree = sourceTree,
            source = source,
            targetParent = targetParent,
            name = name,
            slug = slug,
            creatorId = creatorId,
            createAuthzResource = createAuthzResource
        )
    }

    /**
     * Copies a resource of a loaded resource tree and, recursively, its descendants.
     *
     * Does not query the database, only inserts.
     *
     * @param authzClient authz client
     * @param targetApplication target application
     * @param sourceTree loaded tree the source resource belongs to
     * @param source source resource
     * @param targetParent new parent
     * @param name name for the copy
     * @param slug slug for the copy
     * @param creatorId creator id
     * @param createAuthzResource whether to create a Keycloak protected resource for the copy
     * @return copied resource
     */
    private fun copyTreeResource(
        authzClient: AuthzClient,
        targetApplication: Application,
        sourceTree: ResourceTree,
        source: Resource,
        targetParent: Resource,
        name: String?,
        slug: String?,
        creatorId: UUID,
        createAuthzResource: Boolean
    ): Resource {
        val id = UUID.randomUUID()
        val targetDevice = targetApplication.device
        val targetCustomer = targetDevice?.customer

        val keycloakResourceId = if (createAuthzResource) {
            createProtectedResource(
                authzClient = authzClient,
                resourceId = id,
                customerId = targetCustomer?.id ?: throw CopyException("Could not resolve target customer"),
                deviceId = targetDevice.id ?: throw CopyException("Could not resolve target device"),
                applicationId = targetApplication.id ?: throw CopyException("Could not resolve target application"),
                userId = creatorId
            )
        } else {
            null
        }

        val result = resourceDAO.create(
            id = id,
            orderNumber = source.orderNumber,
            data = source.data,
            keycloakResourceId = keycloakResourceId,
            name = name,
            parent = targetParent,
            slug = slug,
            type = source.type,
            creatorId = creatorId,
            lastModifierId = creatorId
        )

        sourceTree.getProperties(source).forEach {
            resourcePropertyDAO.create(
                id = UUID.randomUUID(),
                key = it.key,
                value = it.value,
                resource = result,
                creatorId = creatorId,
                lastModifierId = creatorId
            )
        }

        sourceTree.getStyles(source).forEach {
            resourceStyleDAO.create(
                id = UUID.randomUUID(),
                key = it.key,
                value = it.value,
                resource = result,
                creatorId = creatorId,
                lastModifierId = creatorId
            )
        }

        sourceTree.getChildren(source).forEach { sourceChild ->
            copyTreeResource(
                authzClient = authzClient,
                targetApplication = targetApplication,
                sourceTree = sourceTree,
                source = sourceChild,
                targetParent = result,
                name = sourceChild.name,
                slug = sourceChild.slug,
                creatorId = creatorId,
                createAuthzResource = createAuthzResources
            )
        }

        return result
    }

    /**
     * Loads given resource and all of its descendants with their properties and styles.
     *
     * Uses one query per tree level plus chunked queries for properties and styles, instead of
     * three queries per resource.
     *
     * @param root root resource
     * @return loaded resource tree
     */
    fun loadResourceTree(root: Resource): ResourceTree {
        val resources = mutableListOf(root)
        val visitedIds = mutableSetOf(root.id)
        val childrenByParentId = mutableMapOf<UUID, List<Resource>>()
        var level = listOf(root)

        while (level.isNotEmpty()) {
            // Chunks split by parent, so each parent's children come from a single ordered query
            val children = level
                .chunked(treeQueryChunkSize)
                .flatMap(resourceDAO::listByParents)
                .filter { visitedIds.add(it.id) }

            children
                .groupBy { it.parent!!.id!! }
                .forEach { (parentId, parentChildren) -> childrenByParentId[parentId] = parentChildren }

            resources.addAll(children)
            level = children
        }

        val resourceChunks = resources.chunked(treeQueryChunkSize)

        val propertiesByResourceId = resourceChunks
            .flatMap(resourcePropertyDAO::listByResources)
            .groupBy { it.resource!!.id!! }

        val stylesByResourceId = resourceChunks
            .flatMap(resourceStyleDAO::listByResources)
            .groupBy { it.resource!!.id!! }

        return ResourceTree(
            root = root,
            resources = resources,
            childrenByParentId = childrenByParentId,
            propertiesByResourceId = propertiesByResourceId,
            stylesByResourceId = stylesByResourceId
        )
    }

    fun shouldCreateAuthzResources(): Boolean {
        return createAuthzResources
    }

    /**
     * Find resource by id
     *
     * @param id resource id
     * @return found resource or null if not found
     */
    fun findResourceById(id: UUID): Resource? {
        return resourceDAO.findById(id)
    }

    /**
     * Find resource by parent and slug
     *
     * @param parent parent resource
     * @param slug resource slug
     * @return found resource or null if not found
     */
    fun findResourceByParentAndSlug(parent: Resource, slug: String): Resource? {
        return resourceDAO.findByParentAndSlug(parent = parent, slug = slug)
    }

    /**
     * Lists resources by parent
     *
     * @param parent parent
     * @param resourceType filter by resource type
     * @return resources
     */
    fun listResourcesByParent(parent: Resource, resourceType: ResourceType?): List<Resource> {
        return resourceDAO.listByParent(parent, resourceType)
    }

    /**
     * Update resource
     *
     * @param resource resource
     * @param orderNumber orderNumber
     * @param data data
     * @param name name
     * @param parent parent
     * @param slug slug
     * @param type type
     * @param lastModifierId last modifier id
     * @return updated resource
     */
    fun updateResource(
        resource: Resource,
        orderNumber: Int?,
        data: String?,
        name: String?,
        parent: Resource?,
        slug: String?,
        type: ResourceType?,
        lastModifierId: UUID?
    ): Resource {
        resourceDAO.updateData(resource, data, lastModifierId)
        resourceDAO.updateName(resource, name, lastModifierId)
        resourceDAO.updateParent(resource, parent, lastModifierId)
        resourceDAO.updateSlug(resource, slug, lastModifierId)
        resourceDAO.updateType(resource, type, lastModifierId)
        resourceDAO.updateOrderNumber(resource, orderNumber, lastModifierId)
        return resource
    }

    /**
     * Lists resource styles
     *
     * @param resource resource
     * @return resource styles
     */
    fun listStyles(resource: Resource?): List<ResourceStyle> {
        return resourceStyleDAO.listByResource(resource)
    }

    /**
     * Lists resource properties
     *
     * @param resource resource
     * @return resource properties
     */
    fun listProperties(resource: Resource?): List<ResourceProperty> {
        return resourcePropertyDAO.listByResource(resource)
    }

    /**
     * Deletes an resource
     *
     * @param authzClient authzClient
     * @param application application
     * @param resource resource to be deleted
     */
    fun delete(authzClient: AuthzClient, application: Application, resource: Resource) {
        val tree = loadResourceTree(root = resource)
        val treeResourceIds = tree.resources.map { it.id }.toSet()

        resourceLockController.list(application = application, resource = null)
            .filter { treeResourceIds.contains(it.resource?.id) }
            .forEach(resourceLockController::deleteResourceLock)

        tree.resources.forEach { treeResource ->
            treeResource.keycloakResorceId?.let { keycloakResourceId ->
                try {
                    authzClient.protection().resource().delete(keycloakResourceId.toString())
                } catch (e: Exception) {
                    if (logger.isErrorEnabled) {
                        logger.error(String.format("Failed to remove Keycloak resource %s ", keycloakResourceId), e)
                    }
                }
            }
        }

        // Properties and styles first, then resources children before parents, so foreign keys hold
        resourcePropertyDAO.deleteAll(tree.resources.flatMap(tree::getProperties))
        resourceStyleDAO.deleteAll(tree.resources.flatMap(tree::getStyles))
        resourceDAO.deleteAll(tree.resources.asReversed())
    }

    /**
     * Sets resource styles
     *
     * @param resource resource
     * @param styles styles
     * @param lastModifierId modifier
     */
    fun setResourceStyles(resource: Resource?, styles: List<KeyValueProperty>, lastModifierId: UUID) {
        val existingStyles = listStyles(resource).associateBy { it.key }.toMutableMap()

        for (meta in styles) {
            val existingStyle = existingStyles.remove(meta.key)
            if (existingStyle == null) {
                createResourceStyle(resource, meta.key, meta.value, lastModifierId)
            } else {
                updateResourceStyle(existingStyle, meta.key, meta.value, lastModifierId)
            }
        }

        existingStyles.values.forEach(this::deleteStyle)
    }

    /**
     * Sets resource properties
     *
     * @param resource resource
     * @param properties properties
     * @param lastModifierId modifier
     */
    fun setResourceProperties(resource: Resource?, properties: List<KeyValueProperty>, lastModifierId: UUID) {
        val existingProperties = listProperties(resource).associateBy { it.key }.toMutableMap()

        for (meta in properties) {
            val existingProperty = existingProperties.remove(meta.key)
            if (existingProperty == null) {
                createResourceProperty(resource, meta.key, meta.value, lastModifierId)
            } else {
                updateResourceProperty(existingProperty, meta.key, meta.value, lastModifierId)
            }
        }

        existingProperties.values.forEach(this::deleteProperty)
    }

    /**
     * Returns whether this resource belongs to given application
     *
     * @param application application
     * @param resource resource
     * @return whether this resource belongs to given application
     */
    fun isApplicationResource(application: Application, resource: Resource): Boolean {
        val resourceApplication = getResourceApplication(resource = resource) ?: return false
        return application.id == resourceApplication.id
    }

    /**
     * Resolves application for given resource
     *
     * @param resource resource
     * @return application or null if not found
     */
    fun getResourceApplication(resource: Resource): Application? {
        val rootResource = getResourceRootResource(resource = resource) ?: return null
        return applicationDAO.findByRootResource(rootResource = rootResource)
    }

    /**
     * Generates unique slug for resource.
     *
     * If desiredSlug ends with numbers, method attempts to use next available sequence
     * otherwise sequence number will be prepended after the name
     *
     * @param desiredSlug desired slug
     * @param parent parent
     * @return unique name
     */
    private fun getUniqueSlug(desiredSlug: String, parent: Resource): String {
        val prefix = desiredSlug.replace("[0-9]*$".toRegex(), "")
        var result = prefix
        var index = 1

        do {
            if (result.isNotEmpty() && resourceDAO.findByParentAndSlug(parent = parent, slug = result) == null) {
                return result
            }

            if (result.isNotEmpty()) {
                index++
            }

            result = "$prefix$index"
        } while (true)
    }

    /**
     * Generates unique slug for resource.
     *
     * If desiredSlug ends with numbers, method attempts to use next available sequence
     * otherwise sequence number will be prepended after the name
     *
     * @param desiredName desired name
     * @param parent parent
     * @return unique name
     */
    private fun getUniqueName(desiredName: String, parent: Resource): String {
        val prefix = desiredName.replace("[0-9]*$".toRegex(), "")
        var result = prefix
        var index = 1

        do {
            if (result.isNotEmpty() && resourceDAO.findByParentAndName(parent = parent, name = result) == null) {
                return result
            }

            if (result.isNotEmpty()) {
                index++
            }

            result = "$prefix$index"
        } while (true)
    }

    /**
     * Create resource property
     *
     * @param resource resource
     * @param key key
     * @param value value
     * @param creatorId creator id
     * @return created resourceProperty
     */
    private fun createResourceProperty(
        resource: Resource?,
        key: String,
        value: String,
        creatorId: UUID
    ): ResourceProperty {
        return resourcePropertyDAO.create(UUID.randomUUID(), key, value, resource, creatorId, creatorId)
    }

    /**
     * Update resource property
     *
     * @param resourceProperty property
     * @param key key
     * @param value value
     * @param lastModifierId last modifier id
     * @return updated resourceProperty
     */
    private fun updateResourceProperty(
        resourceProperty: ResourceProperty,
        key: String,
        value: String,
        lastModifierId: UUID
    ): ResourceProperty {
        resourcePropertyDAO.updateKey(resourceProperty, key, lastModifierId)
        resourcePropertyDAO.updateValue(resourceProperty, value, lastModifierId)
        return resourceProperty
    }

    /**
     * Create resource style
     *
     * @param resource resource
     * @param key key
     * @param value value
     * @param creatorId creator id
     * @return created resourceStyle
     */
    private fun createResourceStyle(resource: Resource?, key: String, value: String, creatorId: UUID): ResourceStyle {
        return resourceStyleDAO.create(UUID.randomUUID(), key, value, resource, creatorId, creatorId)
    }

    /**
     * Update resource style
     *
     * @param resourceStyle resource style
     * @param key key
     * @param value value
     * @param lastModifierId last modifier id
     * @return updated resourceStyle
     */
    private fun updateResourceStyle(
        resourceStyle: ResourceStyle,
        key: String,
        value: String,
        lastModifierId: UUID
    ): ResourceStyle {
        resourceStyleDAO.updateKey(resourceStyle, key, lastModifierId)
        resourceStyleDAO.updateValue(resourceStyle, value, lastModifierId)
        return resourceStyle
    }

    /**
     * Deletes a resource style
     *
     * @param resourceStyle resource style
     */
    private fun deleteStyle(resourceStyle: ResourceStyle) {
        resourceStyleDAO.delete(resourceStyle)
    }

    /**
     * Deletes a resource property
     *
     * @param resourceProperty property style
     */
    private fun deleteProperty(resourceProperty: ResourceProperty) {
        resourcePropertyDAO.delete(resourceProperty)
    }

    /**
     * Resolves root resource for given resource
     *
     * @param resource resource
     * @return root resource or null if not found
     */
    private fun getResourceRootResource(resource: Resource): Resource? {
        var rootResource = resource

        while (rootResource.type != ResourceType.ROOT) {
            rootResource = rootResource.parent ?: return null
        }

        return rootResource
    }

    /**
     * Creates protected resource to Keycloak
     *
     * @param authzClient authz client
     * @param customerId customer id
     * @param deviceId device id
     * @param applicationId application id
     * @param resourceId resource id
     * @param userId userId
     *
     * @return created resource id
     */
    private fun createProtectedResource(
        authzClient: AuthzClient,
        customerId: UUID,
        deviceId: UUID,
        applicationId: UUID,
        resourceId: UUID,
        userId: UUID
    ): UUID? {
        val resourceUri = String.format(
            "/v1/%s/devices/%s/applications/%s/resources/%s",
            customerId,
            deviceId,
            applicationId,
            resourceId
        )

        val keycloakResource = ResourceRepresentation(
            resourceId.toString(),
            protectedResourceScopes,
            resourceUri,
            fi.metatavu.oioi.cm.authz.ResourceType.RESOURCE.type
        )

        keycloakResource.setOwner(userId.toString())
        keycloakResource.ownerManagedAccess = true
        val result = authzClient.protection().resource().create(keycloakResource)
        if (result != null) {
            return UUID.fromString(result.id)
        }

        val resources = authzClient.protection().resource().findByUri(resourceUri)
        return if (resources.isNotEmpty()) {
            UUID.fromString(resources[0].id)
        } else null
    }
}