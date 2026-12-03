import { Component, Suspense, type ErrorInfo, type ReactNode } from 'react';
import { Button, EmptyState, Spinner } from '../ui';

interface Props {
  name: string;
  children: ReactNode;
}

class Boundary extends Component<Props, { error: Error | null }> {
  override state = { error: null as Error | null };

  static getDerivedStateFromError(error: Error) {
    return { error };
  }

  override componentDidCatch(error: Error, info: ErrorInfo) {
    console.error(`Feature "${this.props.name}" crashed`, error, info.componentStack);
  }

  override render() {
    if (this.state.error) {
      return (
        <EmptyState
          icon="info"
          title="Something went wrong"
          description={`The ${this.props.name} screen hit an error. The rest of the app is fine.`}
          action={<Button variant="tonal" onClick={() => this.setState({ error: null })}>Try again</Button>}
        />
      );
    }
    return this.props.children;
  }
}

/** Lazy-loading + crash isolation for one feature, so a broken feature never takes down the shell. */
export function FeatureBoundary({ name, children }: Props) {
  return (
    <Boundary name={name}>
      <Suspense
        fallback={
          <div style={{ display: 'grid', placeItems: 'center', minHeight: '40dvh' }}>
            <Spinner size={32} />
          </div>
        }
      >
        {children}
      </Suspense>
    </Boundary>
  );
}
