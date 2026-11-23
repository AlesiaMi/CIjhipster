import { CommonModule } from '@angular/common';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';

import { FontAwesomeModule } from '@fortawesome/angular-fontawesome';

type ManagerPermission = 'VIEW' | 'COMPETITORS_EDIT' | 'SOURCES_EDIT' | 'COLLECTION_RUN' | 'NEWS_VIEW' | 'ANALYSIS_VIEW';
type TenantStatus = 'PROVISIONING' | 'ACTIVE' | 'SUSPENDED' | 'FAILED';
type TenantRole = 'MANAGER' | 'MEMBER';

interface TenantSummary {
  id: string;
  name: string;
  schemaName: string;
  status: TenantStatus;
  createdAt: string;
  failureReason: string | null;
}

interface TenantMember {
  id: string;
  userId: number;
  login: string;
  role: TenantRole;
  active: boolean;
}

interface ManagerAssignment {
  id: number;
  tenantId: string | null;
  managerId: number;
  managerLogin: string;
  clientUserId: number;
  clientLogin: string;
  active: boolean;
  createdAt: string;
  permissions: ManagerPermission[];
}

interface ManagerAssignmentRequest {
  managerId: number;
  clientUserId: number;
  active: boolean;
  permissions: ManagerPermission[];
}

interface EditableAssignment extends ManagerAssignment {
  saving?: boolean;
}

@Component({
  selector: 'jhi-manager-assignments',
  standalone: true,
  templateUrl: './manager-assignments.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CommonModule, FormsModule, FontAwesomeModule],
})
export class ManagerAssignmentsComponent implements OnInit {
  readonly loading = signal(false);
  readonly loadingTenants = signal(false);
  readonly loadingMembers = signal(false);
  readonly creating = signal(false);
  readonly deletingId = signal<number | null>(null);
  readonly deleteConfirmationId = signal<number | null>(null);
  readonly errorMessage = signal<string | null>(null);
  readonly successMessage = signal<string | null>(null);

  readonly assignments = signal<EditableAssignment[]>([]);
  readonly tenants = signal<TenantSummary[]>([]);
  readonly selectedTenantId = signal<string | null>(null);
  readonly tenantMembers = signal<TenantMember[]>([]);

  readonly selectedTenant = computed(() => this.tenants().find(tenant => tenant.id === this.selectedTenantId()) ?? null);

  // ADMIN видит все назначения, пока организация не выбрана.
  readonly visibleAssignments = computed(() => {
    const tenantId = this.selectedTenantId();
    return tenantId ? this.assignments().filter(assignment => assignment.tenantId === tenantId) : this.assignments();
  });

  // Роли берутся из TenantMembership, а не из общего списка пользователей.
  readonly availableManagers = computed(() => this.tenantMembers().filter(member => member.active && member.role === 'MANAGER'));
  readonly availableClients = computed(() => this.tenantMembers().filter(member => member.active && member.role === 'MEMBER'));

  readonly permissionOptions: { value: ManagerPermission; label: string }[] = [
    { value: 'VIEW', label: 'Просмотр данных клиента' },
    { value: 'COMPETITORS_EDIT', label: 'Редактирование конкурентов' },
    { value: 'SOURCES_EDIT', label: 'Редактирование источников' },
    { value: 'COLLECTION_RUN', label: 'Запуск сбора новостей' },
    { value: 'NEWS_VIEW', label: 'Просмотр новостей' },
    { value: 'ANALYSIS_VIEW', label: 'Просмотр результатов анализа' },
  ];

  newManagerId: number | null = null;
  newClientUserId: number | null = null;
  newPermissions: ManagerPermission[] = ['VIEW'];

  private readonly http = inject(HttpClient);
  private readonly destroyRef = inject(DestroyRef);

  ngOnInit(): void {
    this.loadTenants();
    this.loadAssignments();
  }

  loadTenants(): void {
    this.loadingTenants.set(true);
    this.http
      .get<TenantSummary[]>('/api/admin/tenants')
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: tenants => {
          this.tenants.set(tenants);
          this.loadingTenants.set(false);
        },
        error: (error: HttpErrorResponse) => {
          this.loadingTenants.set(false);
          this.errorMessage.set(this.formatError(error, 'Не удалось загрузить организации.'));
        },
      });
  }

  onTenantChanged(event: Event): void {
    this.selectTenant((event.target as HTMLSelectElement).value || null);
  }

  clearTenantSelection(): void {
    this.selectTenant(null);
  }

  tenantName(tenantId: string | null): string {
    if (!tenantId) {
      return 'Без организации (старое назначение)';
    }

    return this.tenants().find(tenant => tenant.id === tenantId)?.name ?? tenantId;
  }

  loadAssignments(): void {
    this.loading.set(true);
    this.http
      .get<ManagerAssignment[]>('/api/admin/manager-assignments')
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: assignments => {
          this.assignments.set(assignments.map(assignment => ({ ...assignment, permissions: [...assignment.permissions], saving: false })));
          this.loading.set(false);
        },
        error: (error: HttpErrorResponse) => {
          this.loading.set(false);
          this.errorMessage.set(this.formatError(error, 'Не удалось загрузить назначения менеджеров.'));
        },
      });
  }

  createAssignment(): void {
    this.clearMessages();

    if (this.creating()) {
      return;
    }

    const tenantId = this.selectedTenantId();

    if (!tenantId || this.selectedTenant()?.status !== 'ACTIVE') {
      this.errorMessage.set('Сначала выберите активную организацию.');
      return;
    }

    if (this.loadingMembers()) {
      this.errorMessage.set('Дождитесь загрузки участников организации.');
      return;
    }

    if (this.newManagerId === null || this.newClientUserId === null) {
      this.errorMessage.set('Выберите менеджера и клиента.');
      return;
    }

    if (
      !this.availableManagers().some(manager => manager.userId === this.newManagerId) ||
      !this.availableClients().some(client => client.userId === this.newClientUserId)
    ) {
      this.errorMessage.set('Менеджер или клиент не состоит в выбранной организации.');
      return;
    }

    if (this.newManagerId === this.newClientUserId) {
      this.errorMessage.set('Менеджер и клиент должны быть разными пользователями.');
      return;
    }

    const request: ManagerAssignmentRequest = {
      managerId: this.newManagerId,
      clientUserId: this.newClientUserId,
      active: true,
      permissions: [...this.newPermissions],
    };

    this.creating.set(true);

    this.http
      .post<ManagerAssignment>('/api/admin/manager-assignments', request, {
        headers: { 'X-Tenant-Id': tenantId },
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.creating.set(false);
          this.successMessage.set('Назначение создано.');
          this.newManagerId = null;
          this.newClientUserId = null;
          this.newPermissions = ['VIEW'];
          this.loadAssignments();
        },
        error: (error: HttpErrorResponse) => {
          this.creating.set(false);
          this.errorMessage.set(this.formatError(error, 'Не удалось создать назначение.'));
        },
      });
  }

  saveAssignment(assignment: EditableAssignment): void {
    this.clearMessages();

    if (assignment.saving || this.deletingId() === assignment.id) {
      return;
    }

    const tenantId = assignment.tenantId;

    if (!tenantId) {
      this.errorMessage.set('У назначения отсутствует организация. Сначала необходимо перенести старые назначения.');
      return;
    }

    const request: ManagerAssignmentRequest = {
      managerId: assignment.managerId,
      clientUserId: assignment.clientUserId,
      active: assignment.active,
      permissions: [...assignment.permissions],
    };

    this.assignments.update(items => items.map(item => (item.id === assignment.id ? { ...item, saving: true } : item)));

    this.http
      .put<ManagerAssignment>(`/api/admin/manager-assignments/${assignment.id}`, request, {
        headers: { 'X-Tenant-Id': tenantId },
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: updated => {
          this.assignments.update(items =>
            items.map(item => (item.id === assignment.id ? { ...updated, permissions: [...updated.permissions], saving: false } : item)),
          );

          this.successMessage.set(`Назначение ${updated.managerLogin} → ${updated.clientLogin} сохранено.`);
        },
        error: (error: HttpErrorResponse) => {
          this.assignments.update(items => items.map(item => (item.id === assignment.id ? { ...item, saving: false } : item)));

          this.errorMessage.set(this.formatError(error, 'Не удалось сохранить назначение.'));
        },
      });
  }

  setAssignmentActive(assignment: EditableAssignment, checked: boolean): void {
    this.assignments.update(items => items.map(item => (item.id === assignment.id ? { ...item, active: checked } : item)));
  }

  // Двухшаговое подтверждение удаления.
  requestDelete(assignment: EditableAssignment): void {
    this.clearMessages();

    if (this.deletingId() !== null || assignment.saving) {
      return;
    }

    if (this.deleteConfirmationId() !== assignment.id) {
      this.deleteConfirmationId.set(assignment.id);
      return;
    }

    const tenantId = assignment.tenantId;

    if (!tenantId) {
      this.errorMessage.set('Нельзя удалить назначение без организации в tenant-режиме.');
      this.deleteConfirmationId.set(null);
      return;
    }

    this.deletingId.set(assignment.id);

    this.http
      .delete<unknown>(`/api/admin/manager-assignments/${assignment.id}`, {
        headers: { 'X-Tenant-Id': tenantId },
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.assignments.update(items => items.filter(item => item.id !== assignment.id));
          this.deletingId.set(null);
          this.deleteConfirmationId.set(null);
          this.successMessage.set('Назначение удалено.');
        },
        error: (error: HttpErrorResponse) => {
          this.deletingId.set(null);
          this.deleteConfirmationId.set(null);
          this.errorMessage.set(this.formatError(error, 'Не удалось удалить назначение.'));
        },
      });
  }

  cancelDelete(): void {
    this.deleteConfirmationId.set(null);
  }

  hasPermission(permissions: ManagerPermission[], permission: ManagerPermission): boolean {
    return permissions.includes(permission);
  }

  setExistingPermission(assignment: EditableAssignment, permission: ManagerPermission, checked: boolean): void {
    this.assignments.update(items =>
      items.map(item => {
        if (item.id !== assignment.id) {
          return item;
        }

        const permissions = checked
          ? item.permissions.includes(permission)
            ? item.permissions
            : [...item.permissions, permission]
          : item.permissions.filter(existing => existing !== permission);

        return { ...item, permissions };
      }),
    );
  }

  hasNewPermission(permission: ManagerPermission): boolean {
    return this.newPermissions.includes(permission);
  }

  setNewPermission(permission: ManagerPermission, checked: boolean): void {
    if (checked) {
      if (!this.newPermissions.includes(permission)) {
        this.newPermissions = [...this.newPermissions, permission];
      }
      return;
    }

    this.newPermissions = this.newPermissions.filter(existing => existing !== permission);
  }

  private selectTenant(tenantId: string | null): void {
    this.clearMessages();
    this.selectedTenantId.set(tenantId);
    this.tenantMembers.set([]);
    this.newManagerId = null;
    this.newClientUserId = null;
    this.deleteConfirmationId.set(null);

    if (!tenantId) {
      this.loadingMembers.set(false);
      return;
    }

    if (this.tenants().find(tenant => tenant.id === tenantId)?.status !== 'ACTIVE') {
      this.errorMessage.set('Выберите активную организацию.');
      this.selectedTenantId.set(null);
      return;
    }

    this.loadingMembers.set(true);

    this.http
      .get<TenantMember[]>(`/api/admin/tenants/${tenantId}/memberships`)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: members => {
          // Ответ от предыдущего выбора не перезаписывает данные новой организации.
          if (this.selectedTenantId() === tenantId) {
            this.tenantMembers.set(members);
            this.loadingMembers.set(false);
          }
        },
        error: (error: HttpErrorResponse) => {
          if (this.selectedTenantId() === tenantId) {
            this.loadingMembers.set(false);
            this.errorMessage.set(this.formatError(error, 'Не удалось загрузить участников организации.'));
          }
        },
      });
  }

  private clearMessages(): void {
    this.errorMessage.set(null);
    this.successMessage.set(null);
  }

  private formatError(error: HttpErrorResponse, fallback: string): string {
    const detail: unknown = error.error?.detail;
    return typeof detail === 'string' && detail.trim() ? detail : fallback;
  }
}
