import { CommonModule } from '@angular/common';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, ChangeDetectorRef, Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import { IUserManagement } from 'app/entities/admin/user-management/user-management.model';
import { UserManagementService } from 'app/entities/admin/user-management/service/user-management.service';

type TenantStatus = 'PROVISIONING' | 'ACTIVE' | 'SUSPENDED' | 'FAILED';
type MemberRole = 'MANAGER' | 'MEMBER';

interface TenantResponse {
  id: string;
  name: string;
  schemaName: string;
  status: TenantStatus;
  createdAt: string;
  failureReason: string | null;
}

interface MemberResponse {
  id: string;
  userId: number;
  login: string;
  role: MemberRole;
  active: boolean;
}

@Component({
  selector: 'jhi-tenant-management',
  standalone: true,
  imports: [CommonModule],
  templateUrl: './tenant-management.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TenantManagementComponent implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly userService = inject(UserManagementService);
  private readonly cdr = inject(ChangeDetectorRef);
  private readonly destroyRef = inject(DestroyRef);

  readonly tenants = signal<TenantResponse[]>([]);
  readonly selectedTenant = signal<TenantResponse | null>(null);
  readonly memberships = signal<MemberResponse[]>([]);
  readonly users = signal<IUserManagement[]>([]);

  readonly loadingTenants = signal(false);
  readonly loadingMembers = signal(false);
  readonly loadingUsers = signal(false);

  readonly savingTenant = signal(false);
  readonly savingMember = signal(false);
  readonly retryingId = signal<string | null>(null);
  readonly revokingId = signal<string | null>(null);
  readonly revokeConfirmationId = signal<string | null>(null);

  readonly errorMessage = signal<string | null>(null);
  readonly successMessage = signal<string | null>(null);

  readonly newTenantName = signal('');
  readonly newUserId = signal<number | null>(null);
  readonly newRole = signal<MemberRole>('MEMBER');

  readonly availableUsers = computed(() => {
    const requiredAuthority = this.newRole() === 'MANAGER' ? 'ROLE_MANAGER' : 'ROLE_USER';

    return this.users().filter(
      user =>
        user.id != null &&
        user.activated === true &&
        user.authorities?.includes(requiredAuthority) === true &&
        !user.authorities?.includes('ROLE_ADMIN'),
    );
  });

  readonly activeMembers = computed(() => this.memberships().filter(member => member.active));

  readonly inactiveMembers = computed(() => this.memberships().filter(member => !member.active));

  ngOnInit(): void {
    this.loadTenants();
    this.loadUsers();
  }

  loadTenants(): void {
    this.loadingTenants.set(true);

    this.http
      .get<TenantResponse[]>('/api/admin/tenants')
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: tenants => {
          this.tenants.set(tenants);
          this.loadingTenants.set(false);

          const selectedId = this.selectedTenant()?.id;

          if (selectedId) {
            const updated = tenants.find(tenant => tenant.id === selectedId) ?? null;

            this.selectedTenant.set(updated);

            if (updated) {
              this.loadMembers(updated.id);
            } else {
              this.memberships.set([]);
              this.loadingMembers.set(false);
            }
          }

          this.cdr.detectChanges();
        },
        error: error => {
          this.loadingTenants.set(false);
          this.errorMessage.set(this.formatError(error, 'Не удалось загрузить организации.'));

          this.cdr.detectChanges();
        },
      });
  }

  loadUsers(): void {
    this.loadingUsers.set(true);

    this.userService
      .query({
        page: 0,
        size: 1000,
        sort: ['login,asc'],
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: response => {
          this.users.set(response.body ?? []);
          this.loadingUsers.set(false);

          this.cdr.detectChanges();
        },
        error: error => {
          this.loadingUsers.set(false);
          this.errorMessage.set(this.formatError(error, 'Не удалось загрузить пользователей.'));

          this.cdr.detectChanges();
        },
      });
  }

  // Direct native input event.
  onTenantNameInput(event: Event): void {
    const input = event.target as HTMLInputElement;
    this.newTenantName.set(input.value);
    this.cdr.detectChanges();
  }

  // Direct native change event.
  // No ngModel: the role and user list update together.
  onRoleChanged(event: Event): void {
    const select = event.target as HTMLSelectElement;

    const role: MemberRole = select.value === 'MANAGER' ? 'MANAGER' : 'MEMBER';

    this.newRole.set(role);
    this.newUserId.set(null);

    this.cdr.detectChanges();
  }

  onUserChanged(event: Event): void {
    const select = event.target as HTMLSelectElement;
    const value = select.value;

    if (!value) {
      this.newUserId.set(null);
    } else {
      const id = Number(value);
      this.newUserId.set(Number.isSafeInteger(id) && id > 0 ? id : null);
    }

    this.cdr.detectChanges();
  }

  createTenant(event: Event): void {
    event.preventDefault();
    this.clearMessages();

    const name = this.newTenantName().trim();

    if (this.savingTenant()) {
      return;
    }

    if (!name || name.length > 150) {
      this.errorMessage.set('Название организации должно содержать от 1 до 150 символов.');
      return;
    }

    this.savingTenant.set(true);
    this.cdr.markForCheck();

    this.http
      .post<TenantResponse>('/api/admin/tenants', { name })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: tenant => {
          this.savingTenant.set(false);
          this.newTenantName.set('');
          this.selectedTenant.set(tenant);
          this.memberships.set([]);

          this.successMessage.set(`Организация «${tenant.name}» создана.`);

          this.loadTenants();
          this.cdr.detectChanges();
        },
        error: error => {
          this.savingTenant.set(false);
          this.errorMessage.set(this.formatError(error, 'Не удалось создать организацию.'));

          this.loadTenants();
          this.cdr.detectChanges();
        },
      });
  }

  selectTenant(tenant: TenantResponse): void {
    this.clearMessages();

    this.selectedTenant.set(tenant);
    this.memberships.set([]);

    this.newRole.set('MEMBER');
    this.newUserId.set(null);
    this.revokeConfirmationId.set(null);

    this.loadMembers(tenant.id);
    this.cdr.detectChanges();
  }

  loadMembers(tenantId: string): void {
    this.loadingMembers.set(true);
    this.cdr.markForCheck();

    this.http
      .get<MemberResponse[]>(`/api/admin/tenants/${tenantId}/memberships`)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: members => {
          if (this.selectedTenant()?.id !== tenantId) {
            return;
          }

          this.memberships.set(members);
          this.loadingMembers.set(false);

          this.cdr.detectChanges();
        },
        error: error => {
          if (this.selectedTenant()?.id !== tenantId) {
            return;
          }

          this.loadingMembers.set(false);
          this.errorMessage.set(this.formatError(error, 'Не удалось загрузить участников.'));

          this.cdr.detectChanges();
        },
      });
  }

  addMember(event: Event): void {
    event.preventDefault();
    this.clearMessages();

    const tenant = this.selectedTenant();
    const userId = this.newUserId();
    const role = this.newRole();

    if (this.savingMember()) {
      return;
    }

    if (!tenant || tenant.status !== 'ACTIVE') {
      this.errorMessage.set('Выберите активную организацию.');
      return;
    }

    if (userId === null) {
      this.errorMessage.set('Выберите пользователя.');
      return;
    }

    if (!this.availableUsers().some(user => user.id === userId)) {
      this.errorMessage.set('Пользователь не соответствует выбранной роли.');
      return;
    }

    this.savingMember.set(true);
    this.cdr.markForCheck();

    this.http
      .post<MemberResponse>(`/api/admin/tenants/${tenant.id}/memberships`, { userId, role })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: member => {
          this.savingMember.set(false);
          this.newUserId.set(null);

          this.successMessage.set(`Пользователь ${member.login} добавлен.`);

          this.loadMembers(tenant.id);
          this.cdr.detectChanges();
        },
        error: error => {
          this.savingMember.set(false);

          this.errorMessage.set(
            this.formatError(error, 'Не удалось добавить пользователя. Возможно, он уже состоит в другой организации.'),
          );

          this.cdr.detectChanges();
        },
      });
  }

  retryTenant(tenant: TenantResponse): void {
    if (tenant.status !== 'FAILED' || this.retryingId()) {
      return;
    }

    this.clearMessages();
    this.retryingId.set(tenant.id);
    this.cdr.markForCheck();

    this.http
      .post<TenantResponse>(`/api/admin/tenants/${tenant.id}/retry`, {})
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: updated => {
          this.retryingId.set(null);

          this.successMessage.set(`Организация «${updated.name}» успешно восстановлена.`);

          this.loadTenants();
          this.cdr.detectChanges();
        },
        error: error => {
          this.retryingId.set(null);

          this.errorMessage.set(this.formatError(error, 'Не удалось восстановить организацию.'));

          this.loadTenants();
          this.cdr.detectChanges();
        },
      });
  }

  requestRevoke(member: MemberResponse): void {
    if (!member.active) {
      return;
    }

    if (this.revokeConfirmationId() !== member.id) {
      this.revokeConfirmationId.set(member.id);
      this.cdr.detectChanges();
      return;
    }

    const tenant = this.selectedTenant();

    if (!tenant || this.revokingId()) {
      return;
    }

    this.clearMessages();
    this.revokingId.set(member.id);
    this.cdr.markForCheck();

    this.http
      .delete<void>(`/api/admin/tenants/${tenant.id}/memberships/${member.id}`)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.revokingId.set(null);
          this.revokeConfirmationId.set(null);

          this.successMessage.set(`Доступ пользователя ${member.login} отозван.`);

          this.loadMembers(tenant.id);
          this.cdr.detectChanges();
        },
        error: error => {
          this.revokingId.set(null);

          this.errorMessage.set(this.formatError(error, 'Не удалось отозвать доступ.'));

          this.cdr.detectChanges();
        },
      });
  }

  cancelRevoke(): void {
    this.revokeConfirmationId.set(null);
    this.cdr.detectChanges();
  }

  refresh(): void {
    this.clearMessages();
    this.loadTenants();
    this.loadUsers();
  }

  statusLabel(status: TenantStatus): string {
    switch (status) {
      case 'ACTIVE':
        return 'Активна';
      case 'PROVISIONING':
        return 'Создаётся';
      case 'FAILED':
        return 'Ошибка';
      case 'SUSPENDED':
        return 'Приостановлена';
    }
  }

  roleLabel(role: MemberRole): string {
    return role === 'MANAGER' ? 'Менеджер' : 'Пользователь';
  }

  private clearMessages(): void {
    this.errorMessage.set(null);
    this.successMessage.set(null);
  }

  private formatError(error: unknown, fallback: string): string {
    if (error instanceof HttpErrorResponse) {
      const detail = error.error?.detail;

      if (typeof detail === 'string' && detail.trim()) {
        return detail;
      }

      if (error.status === 409) {
        return 'Конфликт: пользователь уже назначен или операция недоступна.';
      }

      if (error.status === 403) {
        return 'Недостаточно прав для выполнения операции.';
      }
    }

    return fallback;
  }
}
