import {
  Drawer,
  DrawerContent,
  DrawerContentBody,
  DrawerPanelContent,
  DrawerHead,
  DrawerActions,
  DrawerCloseButton,
  Title,
} from "@patternfly/react-core";

interface ProxyConfigurationDrawerProps {
  children?: React.ReactNode;
  isExpanded: boolean;
  onClose: () => void;
}

export function ProxyConfigurationDrawer({
  children,
  isExpanded,
  onClose,
}: ProxyConfigurationDrawerProps) {
  return (
    <Drawer isExpanded={isExpanded}>
      <DrawerContent
        panelContent={
          <DrawerPanelContent isResizable>
            <DrawerHead>
              <Title headingLevel="h3">Configuration</Title>
              <DrawerActions>
                <DrawerCloseButton onClick={onClose} />
              </DrawerActions>
            </DrawerHead>

            <DrawerContentBody>{children}</DrawerContentBody>
          </DrawerPanelContent>
        }
      >
        <DrawerContentBody />
      </DrawerContent>
    </Drawer>
  );
}
