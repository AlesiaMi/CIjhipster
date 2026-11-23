import { CommonModule } from '@angular/common';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { finalize } from 'rxjs';

interface OrganizationStatistics {
  tenantId: string;
  tenantName: string;
  status: string;
  competitorsCount: number;
  sourcesCount: number;
  rssCount: number;
  newsCount: number;
  analysisCount: number;
  collectionRunsCount: number;
}

interface GlobalStatistics {
  organizationsCount: number;
  usersCount: number;
  competitorsCount: number;
  sourcesCount: number;
  rssCount: number;
  newsCount: number;
  analysisCount: number;
  collectionRunsCount: number;
  organizations: OrganizationStatistics[];
}

@Component({
  standalone: true,
  selector: 'jhi-admin-ci-dashboard',
  imports: [CommonModule],
  templateUrl: './admin-ci-dashboard.component.html',
  styleUrls: ['./admin-ci-dashboard.component.scss'],
})
export class AdminCiDashboardComponent implements OnInit {
  readonly dashboard = signal<GlobalStatistics | null>(null);
  readonly loading = signal(false);
  readonly errorMessage = signal<string | null>(null);
  readonly searchText = signal('');

  readonly filteredOrganizations = computed(() => {
    const organizations = this.dashboard()?.organizations ?? [];
    const search = this.searchText().trim().toLowerCase();

    if (!search) {
      return organizations;
    }

    return organizations.filter(
      tenant => tenant.tenantName.toLowerCase().includes(search) || tenant.tenantId.toLowerCase().includes(search),
    );
  });

  private readonly http = inject(HttpClient);
  private readonly destroyRef = inject(DestroyRef);

  ngOnInit(): void {
    this.loadDashboard();
  }

  loadDashboard(): void {
    if (this.loading()) {
      return;
    }

    this.loading.set(true);
    this.errorMessage.set(null);

    this.http
      .get<GlobalStatistics>('/api/admin/ci-dashboard/aggregate')
      .pipe(
        finalize(() => this.loading.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: data => {
          this.dashboard.set(data);
        },
        error: (error: HttpErrorResponse) => {
          console.error('Failed to load aggregate dashboard', error);
          this.errorMessage.set(`Не удалось загрузить глобальную статистику (HTTP ${error.status || 'ошибка сети'}).`);
        },
      });
  }

  refresh(): void {
    this.loadDashboard();
  }

  onSearch(event: Event): void {
    this.searchText.set((event.target as HTMLInputElement).value);
  }
}
