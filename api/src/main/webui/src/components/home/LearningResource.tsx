import { Card, CardBody, CardExpandableContent, CardHeader, CardTitle, Content, DataList, DataListCell, DataListItem, DataListItemCells, DataListItemRow, Divider, Flex, FlexItem, Label } from '@patternfly/react-core';
import { ExternalLinkAltIcon } from '@patternfly/react-icons';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';

export function LearningResource() {
  const { t } = useTranslation();
  const [isLearningExpanded, setIsLearningExpanded] = useState(false);

  return (
    <Card
      component="div"
      isFullHeight
      isExpanded={isLearningExpanded}
      isCompact
    >
      <CardHeader onExpand={() => setIsLearningExpanded(!isLearningExpanded)}>
        <Content>
          <Flex
            direction={{ default: 'column' }}
            alignItems={{ default: 'alignItemsFlexStart' }}
            spaceItems={{ default: 'spaceItemsXs' }}
          >
            <FlexItem>
              <CardTitle>
                {t('home.recommendedLearningResources')}
              </CardTitle>
            </FlexItem>
            {!isLearningExpanded && (
              <FlexItem>
                <Label color="orange" isCompact>
                  {t('home.documentation')}
                </Label>
              </FlexItem>
            )}
          </Flex>
        </Content>
      </CardHeader>
      <CardExpandableContent>
        <CardBody>
          <Divider />
          <DataList
            aria-label={t('home.recommendedLearningResources')}
            isCompact
            style={{ paddingTop: '1rem' }}
          >
            <DataListItem aria-labelledby="learning-overview">
              <DataListItemRow style={{ alignItems: 'center', minHeight: '3rem' }}>
                <DataListItemCells
                  dataListCells={[
                    <DataListCell key="overview-label" width={2} style={{ display: 'flex', alignItems: 'center' }}>
                      <span id="learning-overview">{t('learning.labels.overview')}</span>
                    </DataListCell>,
                    <DataListCell key="overview-type" style={{ display: 'flex', alignItems: 'center' }}>
                      <Label color="orange" isCompact>
                        {t('home.documentation')}
                      </Label>
                    </DataListCell>,
                    <DataListCell key="overview-link" style={{ display: 'flex', alignItems: 'center' }}>
                      <a
                        href={t('learning.links.overview')}
                        target="_blank"
                        rel="noopener noreferrer"
                      >
                        {t('home.viewDocumentation')} <ExternalLinkAltIcon />
                      </a>
                    </DataListCell>,
                  ]}
                />
              </DataListItemRow>
            </DataListItem>

            {t('learning.links.gettingStarted') && (
              <DataListItem aria-labelledby="learning-getting-started">
                <DataListItemRow style={{ alignItems: 'center', minHeight: '3rem' }}>
                  <DataListItemCells
                    dataListCells={[
                      <DataListCell key="getting-started-label" width={2} style={{ display: 'flex', alignItems: 'center' }}>
                        <span id="learning-getting-started">
                          {t('learning.labels.gettingStarted')}
                        </span>
                      </DataListCell>,
                      <DataListCell key="getting-started-type" style={{ display: 'flex', alignItems: 'center' }}>
                        <Label color="orange" isCompact>
                          {t('home.documentation')}
                        </Label>
                      </DataListCell>,
                      <DataListCell key="getting-started-link" style={{ display: 'flex', alignItems: 'center' }}>
                        <a
                          href={t('learning.links.gettingStarted')}
                          target="_blank"
                          rel="noopener noreferrer"
                        >
                          {t('home.viewDocumentation')} <ExternalLinkAltIcon />
                        </a>
                      </DataListCell>,
                    ]}
                  />
                </DataListItemRow>
              </DataListItem>
            )}

            {t('learning.links.connecting') && (
              <DataListItem aria-labelledby="learning-connecting">
                <DataListItemRow style={{ alignItems: 'center', minHeight: '3rem' }}>
                  <DataListItemCells
                    dataListCells={[
                      <DataListCell key="connecting-label" width={2} style={{ display: 'flex', alignItems: 'center' }}>
                        <span id="learning-connecting">{t('learning.labels.connecting')}</span>
                      </DataListCell>,
                      <DataListCell key="connecting-type" style={{ display: 'flex', alignItems: 'center' }}>
                        <Label color="orange" isCompact>
                          {t('home.documentation')}
                        </Label>
                      </DataListCell>,
                      <DataListCell key="connecting-link" style={{ display: 'flex', alignItems: 'center' }}>
                        <a
                          href={t('learning.links.connecting')}
                          target="_blank"
                          rel="noopener noreferrer"
                        >
                          {t('home.viewDocumentation')} <ExternalLinkAltIcon />
                        </a>
                      </DataListCell>,
                    ]}
                  />
                </DataListItemRow>
              </DataListItem>
            )}

            <DataListItem aria-labelledby="learning-topic-operator">
              <DataListItemRow style={{ alignItems: 'center', minHeight: '3rem' }}>
                <DataListItemCells
                  dataListCells={[
                    <DataListCell key="topic-operator-label" width={2} style={{ display: 'flex', alignItems: 'center' }}>
                      <span id="learning-topic-operator">
                        {t('learning.labels.topicOperatorUse')}
                      </span>
                    </DataListCell>,
                    <DataListCell key="topic-operator-type" style={{ display: 'flex', alignItems: 'center' }}>
                      <Label color="orange" isCompact>
                        {t('home.documentation')}
                      </Label>
                    </DataListCell>,
                    <DataListCell key="topic-operator-link" style={{ display: 'flex', alignItems: 'center' }}>
                      <a
                        href={t('learning.links.topicOperatorUse')}
                        target="_blank"
                        rel="noopener noreferrer"
                      >
                        {t('home.viewDocumentation')} <ExternalLinkAltIcon />
                      </a>
                    </DataListCell>,
                  ]}
                />
              </DataListItemRow>
            </DataListItem>
            <DataListItem aria-labelledby="learning-kroxylicious-cluster">
              <DataListItemRow style={{ alignItems: 'center', minHeight: '3rem' }}>
                <DataListItemCells
                  dataListCells={[
                    <DataListCell key="kroxylicious-cluster-label" width={2} style={{ display: 'flex', alignItems: 'center' }}>
                      <span id="learning-kroxylicious-cluster">
                        {t('learning.labels.kroxyliciousCluster')}
                      </span>
                    </DataListCell>,
                    <DataListCell key="kroxylicious-cluster-type" style={{ display: 'flex', alignItems: 'center' }}>
                      <Label color="orange" isCompact>
                        {t('home.documentation')}
                      </Label>
                    </DataListCell>,
                    <DataListCell key="kroxylicious-cluster-link" style={{ display: 'flex', alignItems: 'center' }}>
                      <a
                        href={t('learning.links.kroxyliciousCluster')}
                        target="_blank"
                        rel="noopener noreferrer"
                      >
                        {t('home.viewDocumentation')} <ExternalLinkAltIcon />
                      </a>
                    </DataListCell>,
                  ]}
                />
              </DataListItemRow>
            </DataListItem>
          </DataList>
        </CardBody>
      </CardExpandableContent>
    </Card>
  )
}
