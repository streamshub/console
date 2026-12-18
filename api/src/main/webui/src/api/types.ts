/**
 * API Type Definitions
 * 
 * These types match the API responses from the Quarkus backend.
 * Copied and adapted from the existing Next.js implementation.
 */

// Common types

// All `meta` properties are generic records with can be extended with type-specific properties.
export type AbstractMeta = Record<string, unknown>;

export type PaginationMeta = {
  total: number;
  pageNumber: number;
  rangeTruncated: boolean;
};

export interface ListResponse<T extends Resource, M extends AbstractMeta = AbstractMeta> {
  meta?: M & {
    page: PaginationMeta;
  };
  links?: {
    first?: string;
    last?: string;
    prev?: string;
    next?: string;
  };
  data?: T[];
  included?: Resource[];
  errors?: ErrorObject[];
}

export interface ApiResponse<T> {
  data?: T;
  errors?: ErrorObject[];
  meta?: AbstractMeta;
  links?: {
    first?: string;
    last?: string;
    prev?: string;
    next?: string;
  };
}

export interface ErrorObject {
  id: string;
  status: string;
  code?: string;
  title: string;
  detail?: string;
  source?: {
    pointer?: string;
    parameter?: string;
    header?: string;
  };
}

export interface ResourceIdentifier {
  type: string;
  id: string;
}

export interface MetaWithPrivileges extends AbstractMeta {
  privileges?: string[];
}

export type ResourceRelationships = Record<string, {
  data?: ResourceIdentifier | ResourceIdentifier[] | unknown[] | null;
  meta?: Record<string, unknown>;
} | null>;

export interface Resource {
  type: string;
  id: string;
  attributes?: Record<string, unknown>;
  relationships?: ResourceRelationships;
  meta?: AbstractMeta;
}

// Kafka Cluster types
export interface KafkaClusterListener {
  name: string;
  bootstrapServers: string;
  type?: 'internal' | 'external' | string;
  authType?: string;
}

export interface JsonApiError {
  status?: string;
  title?: string;
  detail?: string | null;
  meta?: Record<string, unknown> & { type?: 'error' };
}

export interface VirtualClusterGateway {
  name: string;
  protocol?: 'TCP' | 'TLS' | string | null;
  bootstrapServer?: string | null;
}

export interface TargetCluster {
  namespace?: string | null;
  name?: string | null;
  clusterId?: string | JsonApiError | null;
}

export interface KafkaClusterCondition {
  type?: string;
  status?: string;
  reason?: string;
  message?: string;
  lastTransitionTime?: string;
}

export interface KafkaCluster extends Resource {
  id: string;
  type: 'kafkas';
  attributes: {
    name: string;
    namespace?: string;
    status?: string;
    kafkaVersion?: string;
    creationTimestamp?: string;
    cruiseControlEnabled?: boolean;
    listeners?: KafkaClusterListener[];
    conditions?: KafkaClusterCondition[];
    gateways?: VirtualClusterGateway[] | null;
    targetClusters?: TargetCluster[] | null;
  };
  meta?: AbstractMeta & MetaWithPrivileges & {
    authentication?: {
      method: string;
    };
    kind?: string;
    managed?: boolean;
    reconciliationPaused?: boolean;
  };
}

// Topic types
export interface Partition {
  partition: number;
  status: 'FullyReplicated' | 'UnderReplicated' | 'Offline';
  leaderId?: number;
  replicas: Array<{
    nodeId: number;
    nodeRack?: string;
    inSync: boolean;
    localStorage?: {
      size: number;
      offsetLag: number;
      future: boolean;
    };
  }>;
  offsets?: {
    earliest?: { offset?: number; timestamp?: string; leaderEpoch?: number };
    latest?: { offset?: number; timestamp?: string; leaderEpoch?: number };
    maxTimestamp?: { offset?: number; timestamp?: string; leaderEpoch?: number };
    timestamp?: { offset?: number; timestamp?: string; leaderEpoch?: number };
  } | null;
  leaderLocalStorage?: number;
}

export interface ConfigValue {
  value?: string;
  source: string;
  sensitive: boolean;
  readOnly: boolean;
  type: string;
  documentation?: string;
}

export type TopicStatusSummary = {
  FullyReplicated?: number;
  UnderReplicated?: number;
  PartiallyOffline?: number;
  Offline?: number;
  Unknown?: number;
};

export interface TopicListMeta extends MetaWithPrivileges {
  page: PaginationMeta;
  summary: {
    statuses: TopicStatusSummary;
    totalPartitions: number;
  };
}

export interface Topic {
  id: string;
  type: 'topics';
  meta?: MetaWithPrivileges & {
    managed?: boolean;
  };
  attributes: {
    name: string;
    status?: 'FullyReplicated' | 'UnderReplicated' | 'PartiallyOffline' | 'Offline' | 'Unknown';
    visibility?: 'internal' | 'external';
    partitions?: Partition[];
    numPartitions?: number | null;
    authorizedOperations?: string[];
    configs?: Record<string, ConfigValue> | AttributeError;
    totalLeaderLogBytes?: number | null;
  };
  relationships?: {
    groups?: {
      meta?: {
        count?: number;
      };
      data?: unknown[];
    } | null;
  };
}

/**
 * Error returned in place of a resource attribute (for example, group
 * `configs`) when the server was unable to produce the attribute value.
 */
export interface AttributeError {
  meta?: { type?: string };
  title: string;
  detail?: string;
}

// Group types
export type GroupState =
  | 'UNKNOWN'
  | 'PREPARING_REBALANCE'
  | 'COMPLETING_REBALANCE'
  | 'STABLE'
  | 'DEAD'
  | 'EMPTY'
  | 'ASSIGNING'
  | 'RECONCILING';

export type GroupType = 'Classic' | 'Consumer' | 'Share' | 'Streams';

export interface PartitionKey {
  topicId?: string;
  topicName: string;
  partition: number;
}

export interface OffsetAndMetadata {
  topicId?: string;
  topicName: string;
  partition: number;
  offset: number | null;
  logEndOffset?: number;
  lag?: number;
  metadata?: string;
  leaderEpoch?: number;
}

export interface MemberDescription {
  memberId: string;
  groupInstanceId?: string | null;
  clientId: string;
  host: string;
  assignments?: PartitionKey[];
}

export interface Group extends Resource {
  type: 'groups';
  meta?: MetaWithPrivileges & {
    describeAvailable?: boolean;
  };
  attributes: {
    groupId: string;
    type?: GroupType | null;
    protocol?: string | null;
    simpleConsumerGroup?: boolean;
    state: GroupState;
    members?: MemberDescription[] | null;
    partitionAssignor?: string | null;
    coordinator?: {
      id: string;
      type: 'nodes';
      attributes: {
        nodeId: number;
        host?: string;
        port?: number;
        rack?: string;
      };
    } | null;
    authorizedOperations?: string[] | null;
    offsets?: OffsetAndMetadata[] | null;
    configs?: Record<string, ConfigValue> | AttributeError;
  };
}

export interface GroupsResponse {
  data: Group[];
  meta: MetaWithPrivileges & {
    page: {
      total?: number;
      pageNumber?: number;
    };
  };
  links: {
    first: string | null;
    prev: string | null;
    next: string | null;
    last: string | null;
  };
}

// Node types
// Node types
export type NodeRoles = 'broker' | 'controller';

export type BrokerStatus =
  | 'NotRunning'
  | 'Starting'
  | 'Recovery'
  | 'Running'
  | 'PendingControlledShutdown'
  | 'ShuttingDown'
  | 'Unknown';

export type ControllerStatus =
  | 'QuorumLeader'
  | 'QuorumFollower'
  | 'QuorumFollowerLagged'
  | 'Unknown';

export interface NodePoolMeta {
  roles: string[];
  count: number;
}

export type NodePools = Record<string, NodePoolMeta>;

export type NodeStatuses = Record<
  'brokers' | 'controllers' | 'combined',
  Record<string, number>
>;

export interface NodeListMeta extends MetaWithPrivileges {
  summary: {
    nodePools: NodePools;
    statuses: NodeStatuses;
    leaderId?: string;
  };
}

export interface Node extends Resource {
  id: string;
  type: 'nodes';
  meta?: MetaWithPrivileges;
  attributes: {
    host?: string | null;
    port?: number | null;
    rack?: string | null;
    nodePool?: string | null;
    kafkaVersion?: string | null;
    roles?: NodeRoles[] | null;
    metadataState?: {
      status: 'leader' | 'follower' | 'observer';
      logEndOffset: number;
      lag: number;
    } | null;
    broker?: {
      status: BrokerStatus;
      replicaCount: number;
      leaderCount: number;
    } | null;
    controller?: {
      status: ControllerStatus;
    } | null;
    storageUsed?: number | null;
    storageCapacity?: number | null;
  };
}

export interface NodeConfigResponse {
  data: {
    id?: string;
    type: string;
    meta?: Record<string, unknown>;
    attributes: Record<string, ConfigValue>;
  };
}

// Metadata types
export interface Metadata {
  id: string;
  type: 'metadata';
  attributes: {
    version: string;
    platform: string;
    options: {
      showLearning: boolean;
    };
    security: {
      oidcEnabled: boolean;
    };
  };
}

export interface MetadataResponse {
  data: Metadata;
}

// Kafka Record (Message) types
export interface RelatedSchema {
  meta?: {
    artifactType?: string;
    name?: string;
    errors?: ErrorObject[];
  } | null;
  links?: {
    content: string;
  } | null;
  data?: {
    type: 'schemas';
    id: string;
  };
}

export interface ContentMeta {
  type: string;
  encoding?: string;
  omitted?: boolean;
  truncated?: boolean;
}

export interface KafkaRecord {
  type: 'records';
  meta?: {
    content?: {
      key?: ContentMeta;
      value?: ContentMeta;
      headers?: Record<string, ContentMeta>;
    };
  };
  attributes: {
    partition: number;
    offset: number;
    timestamp: string;
    timestampType: string;
    headers: Record<string, string>;
    key: string | null;
    value: string | null;
    size?: number;
  };
  relationships: {
    keySchema?: RelatedSchema | null;
    valueSchema?: RelatedSchema | null;
  };
}

export interface KafkaRecordResponse {
  data: KafkaRecord;
  meta?: Record<string, unknown> | null;
}

// Search params for messages
export type SearchParams = {
  partition?: number;
  limit: number;
  query?: {
    value: string;
    where: 'headers' | 'key' | 'value' | 'everywhere';
  };
  from:
    | { type: 'timestamp'; value: string }
    | { type: 'epoch'; value: number }
    | { type: 'offset'; value: number }
    | { type: 'latest' };
};

// Rebalance types
export type RebalanceStatus =
  | 'New'
  | 'PendingProposal'
  | 'ProposalReady'
  | 'Rebalancing'
  | 'Stopped'
  | 'NotReady'
  | 'Ready'
  | 'ReconciliationPaused';

export type RebalanceMode = 'full' | 'add-brokers' | 'remove-brokers';

// Metrics types
export interface MetricValue {
  value: string;
  nodeId?: string;
}

export interface MetricRange {
  range: Array<[string, string]>; // [timestamp, value] tuples
  nodeId?: string;
}

export interface Metrics {
  values: Record<string, MetricValue[]>;
  ranges: Record<string, MetricRange[]>;
}

export interface NodeMetricsResponse {
  data: {
    attributes: {
      metrics?: Metrics | null;
    };
  };
}

export interface TopicMetricsResponse {
  data: {
    id: string;
    type: 'topicMetrics';
    attributes: {
      metrics?: Metrics | null;
    };
  };
}

// Time duration options for metrics (in seconds)
export type MetricsDuration = 300 | 900 | 3600 | 21600 | 43200 | 86400; // 5min, 15min, 1hr, 6hr, 12hr, 1d

export interface BrokerCapacity {
  cpu: string | null;
  inboundNetwork: string | null;
  outboundNetwork: string | null;
  overrides: Array<{
    brokers: number[] | null;
    cpu: string | null;
    inboundNetwork: string | null;
    outboundNetwork: string | null;
  }>;
}

export interface BrokerLoadImpact {
  before?: number;
  after?: number;
  diff?: number;
}

export interface OptimizationProposal {
  brokerImpact?: Record<string, Record<string, BrokerLoadImpact>> | null;
}

export interface OptimizationResult {
  numIntraBrokerReplicaMovements?: number;
  numReplicaMovements?: number;
  onDemandBalancednessScoreAfter?: number;
  afterBeforeLoadConfigMap?: string;
  intraBrokerDataToMoveMB?: number;
  monitoredPartitionsPercentage?: number;
  provisionRecommendation?: string;
  excludedBrokersForReplicaMove?: string[] | null;
  excludedBrokersForLeadership?: string[] | null;
  provisionStatus?: string;
  onDemandBalancednessScoreBefore?: number;
  recentWindows?: number;
  dataToMoveMB?: number;
  excludedTopics?: string[] | null;
  numLeaderMovements?: number;
}

export interface RebalanceCondition {
  type?: string;
  status?: string;
  reason?: string;
  message?: string;
  lastTransitionTime?: string;
}

export interface Rebalance {
  id: string;
  type: 'kafkaRebalances';
  meta?: MetaWithPrivileges & {
    autoApproval?: boolean;
    allowedActions: string[];
    page?: {
      cursor: string;
    };
    managed?: boolean;
  };
  attributes: {
    name: string;
    namespace?: string;
    creationTimestamp: string;
    status: RebalanceStatus | null;
    mode: RebalanceMode;
    brokers: number[] | null;
    brokerCapacity?: BrokerCapacity;
    sessionId?: string | null;
    optimizationResult?: OptimizationResult;
    goals?: string[] | null;
    optimizationProposal?: OptimizationProposal | null;
    conditions?: RebalanceCondition[] | null;
  };
}

export interface RebalancesResponse {
  data: Rebalance[];
  meta: MetaWithPrivileges & {
    page: {
      total: number;
      pageNumber?: number;
    };
  };
  links: {
    first: string | null;
    prev: string | null;
    next: string | null;
    last: string | null;
  };
}

export interface RebalanceResponse {
  data: Rebalance;
}

// Kafka Connect types
export type ConnectorState =
  | 'UNASSIGNED'
  | 'RUNNING'
  | 'PAUSED'
  | 'STOPPED'
  | 'FAILED'
  | 'RESTARTING';

export type ConnectorType =
  | 'source'
  | 'sink'
  | 'source:mm'
  | 'source:mm-checkpoint'
  | 'source:mm-heartbeat';

export interface ConnectorConfig {
  [key: string]: string | null | undefined;
}

export interface Plugin {
  class: string;
  type: ConnectorType;
  version: string;
}

export interface Connector extends Resource {
  type: 'connectors';
  attributes: {
    name: string;
    namespace?: string | null;
    creationTimestamp?: string | null;
    type: ConnectorType;
    state: ConnectorState;
    trace?: string | null;
    workerId?: string;
    topics?: string[];
    config?: ConnectorConfig;
  };
  relationships?: {
    connectCluster?: {
      data: {
        type: 'connects';
        id: string;
      } | null;
    };
  };
  meta?: {
    page?: {
      cursor: string;
    };
    managed?: boolean;
  };
}

export interface EnrichedConnector extends Connector {
  connectClusterId: string | null;
  connectClusterName: string | null;
  replicas: number | null;
}

export interface ConnectCluster extends Resource {
  type: 'connects';
  attributes: {
    name: string;
    namespace?: string | null;
    creationTimestamp?: string | null;
    commit?: string;
    kafkaClusterId?: string;
    version?: string;
    replicas?: number | null;
    plugins?: Plugin[];
  };
  meta?: {
    managed: boolean;
    page?: {
      cursor: string;
    };
  };
  relationships?: {
    kafkaClusters?: {
      data: Array<{
        type: 'kafkas';
        id: string;
      }>;
    };
    connectors?: {
      data: Array<{
        type: 'connectors';
        id: string;
      }>;
    };
  };
}

export interface ConnectorsResponse {
  data: Connector[];
  meta: {
    page: {
      total?: number;
      pageNumber?: number;
    };
  };
  links: {
    first: string | null;
    prev: string | null;
    next: string | null;
    last: string | null;
  };
  included?: ConnectCluster[];
}

export interface ConnectClustersResponse {
  data: ConnectCluster[];
  meta: {
    page: {
      total?: number;
      pageNumber?: number;
    };
  };
  links: {
    first: string | null;
    prev: string | null;
    next: string | null;
    last: string | null;
  };
  included?: Connector[];
}

export interface ConnectorTask {
  id: string;
  type: 'connectorTasks';
  attributes: {
    taskId: number;
    config?: ConnectorConfig;
    state: ConnectorState;
    workerId: string;
  };
}

export interface ConnectorDetailResponse {
  data: Connector & {
    relationships: {
      connectCluster: {
        data: {
          type: 'connects';
          id: string;
        };
      };
      tasks: {
        data: Array<{
          type: 'connectorTasks';
          id: string;
        }>;
      };
    };
  };
  included: Array<ConnectCluster | ConnectorTask>;
}

export interface ConnectClusterDetailResponse {
  data: ConnectCluster & {
    relationships: {
      connectors: {
        data: Array<{
          type: 'connectors';
          id: string;
        }>;
      };
    };
  };
  included?: Connector[];
}

// Kafka User types
export interface Authorization {
  type: string;
  resourceName?: string | null;
  patternType?: string | null;
  host?: string | null;
  operations: string[];
  permissionType: string;
}

export interface KafkaUser extends Resource {
  type: 'kafkaUsers';
  meta?: MetaWithPrivileges;
  attributes: {
    name: string;
    namespace?: string | null;
    creationTimestamp?: string | null;
    username: string;
    authenticationType: string;
    authorization?: {
      accessControls: Authorization[];
    } | null;
  };
}

export interface UsersResponse {
  data: KafkaUser[];
  meta: MetaWithPrivileges & {
    page: {
      total?: number;
      pageNumber?: number;
    };
  };
  links: {
    first: string | null;
    prev: string | null;
    next: string | null;
    last: string | null;
  };
}

export interface UserResponse {
  data: KafkaUser;
}

// Reset Offset API types
export interface OffsetResetRequest {
  topicId: string;
  partition?: number;
  offset: string | number | null;
  metadata?: string;
}

export interface OffsetResetResult {
  topicId?: string;
  topicName: string;
  partition: number;
  offset: number | null;
  metadata?: string;
}

export type ClusterType = 'kafka' | 'virtual';

export type ClusterSearchParams = {
  name?: string;
  type?: ClusterType;
  namespace?: string;
  proxy?: string;
};

export interface ProxyResourceQuantities {
  cpu?: string | null;
  memory?: string | null;
}

export interface ProxyResources {
  limits?: ProxyResourceQuantities | null;
  requests?: ProxyResourceQuantities | null;
}

export interface ProxyVirtualCluster {
  name: string;
  ready?: boolean | null;
}

export interface KafkaProxy extends Resource {
  id: string;
  type: 'kafkaProxies'; 
  attributes: {
    name: string;
    namespace: string;
    creationTimestamp?: string;
    conditions?: KafkaClusterCondition[] | null; 
    replicas?: number | null;
    virtualClusters?: ProxyVirtualCluster[] | null;
    serviceAccountName?: string | null;
    resources?: ProxyResources | null;
    manifest?: string;
  };
  meta?: AbstractMeta & MetaWithPrivileges;
}

export interface ProxyResourceQuantities {
  cpu?: string | null;
  memory?: string | null;
}

export interface ProxyResources {
  limits?: ProxyResourceQuantities | null;
  requests?: ProxyResourceQuantities | null;
}

export interface ProxyVirtualCluster {
  name: string;
  ready?: boolean | null;
}


/**
 * An entry in a virtual cluster's filter chain, as returned by
 * `GET /api/kafkas/{clusterId}/filters`.
 *
 * A filter the user may not see stays in its position as a "restricted"
 * entry: `meta.restricted` is true, it has a placeholder id and no attribute
 * values. A filter used more than once appears once per use, with the same id.
 */
export interface ProxyFilter extends Resource {
  id: string;
  type: 'kafkaProxyFilters';
  attributes: {
    name?: string | null;
    /** `spec.type` exactly as written (short name or class name), or an error. */
    filterType?: string | JsonApiError | null;
    /**
     * The filter's manifest as an object, or an error. Not returned by the
     * list endpoint unless requested; returned by default when describing.
     */
    manifest?: Record<string, unknown> | JsonApiError | null;
  };
  meta?: MetaWithPrivileges & { restricted?: boolean };
}
